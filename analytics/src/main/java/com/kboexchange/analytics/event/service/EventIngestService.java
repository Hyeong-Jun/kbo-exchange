package com.kboexchange.analytics.event.service;

import com.kboexchange.analytics.event.domain.EventDefinition;
import com.kboexchange.analytics.event.domain.EventDictionary;
import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.event.domain.RejectReason;
import com.kboexchange.analytics.event.dto.IngestResult;
import com.kboexchange.analytics.event.dto.RawEvent;
import com.kboexchange.analytics.event.repository.ConsentReader;
import com.kboexchange.analytics.event.repository.EventRawRepository;
import com.kboexchange.analytics.event.repository.UserIdentityRepository;
import com.kboexchange.analytics.global.config.AnalyticsProperties;
import com.kboexchange.domain.global.KoreaTime;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 브라우저 이벤트 수집(POST /api/events, docs/api/analytics.md '수집 API').
 *
 * <ul>
 *   <li>사용 통계가 ON 이 아니면 아무것도 저장하지 않고 consent=OFF 를 돌려준다</li>
 *   <li>묶음이 틀리면(50개 넘음, 64KB 넘음, JSON 아님, sentAt 없음) 전체를 거부하고, 이벤트 하나가 틀리면 그것만 거부한다</li>
 *   <li>user_id 는 세션 사용자다. 본문의 user_id·userId 는 읽지 않는다</li>
 *   <li>시각 보정: event_ts = clientTs + (received_at − sentAt). 미래면 received_at. 사흘 넘게 늦으면 late</li>
 *   <li>식별자 연결: 묶음의 anonId 마다 (anonId, 세션 사용자)를 남기고, 로그인 전 기록은 그 기기에 처음 연결된 사용자 것만 받는다</li>
 * </ul>
 * 업무 트랜잭션과 상관없이 바로 저장한다. 저장이 실패하면 예외가 나가고 트래커가 같은 eventId 로 다시 보낸다.
 */
@Service
public class EventIngestService {

    private static final Pattern UUID = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final int SCREEN_MAX = 30;
    private static final int APP_VERSION_MAX = 20;
    private static final int PLATFORM_MAX = 20;

    private final ConsentReader consentReader;
    private final EventRawRepository eventRawRepository;
    private final UserIdentityRepository identityRepository;
    private final IngestCounters counters;
    private final AnalyticsProperties properties;
    private final ObjectMapper objectMapper;

    public EventIngestService(ConsentReader consentReader,
                              EventRawRepository eventRawRepository,
                              UserIdentityRepository identityRepository,
                              IngestCounters counters,
                              AnalyticsProperties properties,
                              ObjectMapper objectMapper) {
        this.consentReader = consentReader;
        this.eventRawRepository = eventRawRepository;
        this.identityRepository = identityRepository;
        this.counters = counters;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /** 검사를 통과한 이벤트와 로그인 전 기록인지. */
    private record Candidate(RawEvent event, boolean preLogin) {
    }

    /** 이벤트 하나를 거부할 때 던져 검사를 끝낸다. */
    private static final class Reject extends RuntimeException {
        final RejectReason reason;

        Reject(RejectReason reason) {
            super(null, null, false, false);
            this.reason = reason;
        }
    }

    public IngestResult ingest(long userId, byte[] body, Instant receivedAt) {
        if (!consentReader.isTrackingAllowed(userId)) {
            return IngestResult.consentOff();
        }
        if (body == null || body.length > properties.maxBatchBytes()) {
            throw new InvalidEventBatchException("본문이 없거나 " + properties.maxBatchBytes() + "바이트를 넘었다");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (JacksonException e) {
            throw new InvalidEventBatchException("JSON 이 아니다");
        }
        if (root == null || !root.isObject()) {
            throw new InvalidEventBatchException("본문이 JSON 객체가 아니다");
        }
        Instant sentAt = parseInstant(root.get("sentAt"))
                .orElseThrow(() -> new InvalidEventBatchException("sentAt 이 없거나 시각이 아니다"));
        JsonNode events = root.get("events");
        if (events == null || !events.isArray()) {
            throw new InvalidEventBatchException("events 가 배열이 아니다");
        }
        if (events.size() > properties.maxBatchEvents()) {
            throw new InvalidEventBatchException("이벤트가 " + properties.maxBatchEvents() + "개를 넘었다");
        }

        LocalDate receivedDay = KoreaTime.dateOf(receivedAt);
        Duration skew = Duration.between(sentAt, receivedAt);
        List<IngestResult.Rejected> rejected = new ArrayList<>();
        List<Candidate> candidates = new ArrayList<>();
        for (JsonNode node : events) {
            try {
                candidates.add(toCandidate(userId, node, skew, receivedAt));
            } catch (Reject r) {
                rejected.add(new IngestResult.Rejected(eventIdText(node), r.reason.name()));
                counters.rejected(receivedDay, EventSource.CLIENT, r.reason);
            }
        }

        // 식별자 연결은 검사를 통과한 이벤트의 anonId 로 한다(로그인 전 기록 판정 전에).
        Set<String> anonIds = new LinkedHashSet<>();
        candidates.forEach(c -> {
            if (c.event().anonId() != null) {
                anonIds.add(c.event().anonId());
            }
        });
        anonIds.forEach(anonId -> identityRepository.link(anonId, userId, receivedAt));

        Map<String, Boolean> ownsDevice = new HashMap<>();
        List<RawEvent> accepted = new ArrayList<>();
        for (Candidate c : candidates) {
            if (c.preLogin()) {
                boolean owner = ownsDevice.computeIfAbsent(c.event().anonId(),
                        anonId -> identityRepository.firstUserOf(anonId).map(first -> first == userId).orElse(false));
                if (!owner) {
                    rejected.add(new IngestResult.Rejected(c.event().eventId(), RejectReason.OTHER_USER_DEVICE.name()));
                    counters.rejected(receivedDay, EventSource.CLIENT, RejectReason.OTHER_USER_DEVICE);
                    continue;
                }
            }
            accepted.add(c.event());
        }

        eventRawRepository.insertAll(accepted);
        long late = accepted.stream().filter(RawEvent::late).count();
        counters.received(receivedDay, EventSource.CLIENT, accepted.size(), late);
        return new IngestResult(accepted.size(), rejected, IngestResult.CONSENT_ON);
    }

    private Candidate toCandidate(long userId, JsonNode node, Duration skew, Instant receivedAt) {
        if (node == null || !node.isObject()) {
            throw new Reject(RejectReason.INVALID_FORMAT);
        }
        String eventId = uuid(node.get("eventId"), true);
        JsonNode nameNode = node.get("name");
        String name = nameNode != null && nameNode.isString() ? nameNode.stringValue() : null;
        EventDefinition definition = EventDictionary.find(name, EventSource.CLIENT)
                .orElseThrow(() -> new Reject(RejectReason.UNKNOWN_EVENT));
        String anonId = uuid(node.get("anonId"), false);
        String screen = optionalText(node.get("screen"), SCREEN_MAX);
        if (screen != null && !EventDictionary.SCREENS.contains(screen)) {
            throw new Reject(RejectReason.INVALID_PROPS);
        }
        Instant clientTs = parseInstant(node.get("clientTs")).orElseThrow(() -> new Reject(RejectReason.INVALID_FORMAT));
        String appVersion = optionalText(node.get("appVersion"), APP_VERSION_MAX);
        String platform = optionalText(node.get("platform"), PLATFORM_MAX);
        boolean preLogin = optionalBoolean(node.get("preLogin"));
        if (preLogin && anonId == null) {
            throw new Reject(RejectReason.INVALID_FORMAT);
        }
        EventDefinition.PropsCheck props = definition.checkStrict(node.get("props"));
        if (!props.ok()) {
            throw new Reject(props.reason());
        }

        Instant eventTs = clientTs.plus(skew);
        if (eventTs.isAfter(receivedAt)) {
            eventTs = receivedAt;
        }
        boolean late = Duration.between(eventTs, receivedAt).compareTo(properties.lateAfter()) > 0;
        String propsJson = props.props().isEmpty() ? null : objectMapper.writeValueAsString(props.props());
        RawEvent event = new RawEvent(eventId, definition.name(), EventSource.CLIENT, userId, anonId, screen, propsJson,
                clientTs, eventTs, receivedAt, late, appVersion, platform);
        return new Candidate(event, preLogin);
    }

    private static String eventIdText(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        JsonNode id = node.get("eventId");
        if (id == null || !id.isString()) {
            return null;
        }
        String text = id.stringValue();
        return text.length() > 64 ? text.substring(0, 64) : text;
    }

    /** UUID 문자열(소문자로 맞춤). required 가 아니면 없거나 null 일 때 null. */
    private static String uuid(JsonNode node, boolean required) {
        if (node == null || node.isNull()) {
            if (required) {
                throw new Reject(RejectReason.INVALID_FORMAT);
            }
            return null;
        }
        if (!node.isString() || !UUID.matcher(node.stringValue()).matches()) {
            throw new Reject(RejectReason.INVALID_FORMAT);
        }
        return node.stringValue().toLowerCase(Locale.ROOT);
    }

    private static String optionalText(JsonNode node, int maxLength) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isString()) {
            throw new Reject(RejectReason.INVALID_FORMAT);
        }
        if (node.stringValue().length() > maxLength) {
            throw new Reject(RejectReason.TOO_LONG);
        }
        return node.stringValue();
    }

    private static boolean optionalBoolean(JsonNode node) {
        if (node == null || node.isNull()) {
            return false;
        }
        if (!node.isBoolean()) {
            throw new Reject(RejectReason.INVALID_FORMAT);
        }
        return node.booleanValue();
    }

    private static Optional<Instant> parseInstant(JsonNode node) {
        if (node == null || !node.isString()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Instant.parse(node.stringValue()));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
