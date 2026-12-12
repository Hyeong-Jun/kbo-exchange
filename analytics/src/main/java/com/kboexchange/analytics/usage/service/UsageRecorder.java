package com.kboexchange.analytics.usage.service;

import com.kboexchange.analytics.event.domain.EventDefinition;
import com.kboexchange.analytics.event.domain.EventDictionary;
import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.event.domain.RejectReason;
import com.kboexchange.analytics.event.domain.UuidV7;
import com.kboexchange.analytics.event.dto.RawEvent;
import com.kboexchange.analytics.event.repository.ConsentReader;
import com.kboexchange.analytics.event.service.IngestCounters;
import com.kboexchange.domain.global.KoreaTime;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * 서버 사용 기록 한 건을 만든다. {@link TrackUsageAspect}가 부른다.
 * 로그인 안 함, 사용 통계가 ON 이 아님(요청마다 DB 의 지금 값), 10초 안 중복이면 건너뛴다.
 */
@Service
public class UsageRecorder {

    private final ObjectProvider<CurrentUserIdProvider> currentUser;
    private final ConsentReader consentReader;
    private final UsageDeduplicator deduplicator;
    private final UsageEventBuffer buffer;
    private final IngestCounters counters;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public UsageRecorder(ObjectProvider<CurrentUserIdProvider> currentUser,
                         ConsentReader consentReader,
                         UsageDeduplicator deduplicator,
                         UsageEventBuffer buffer,
                         IngestCounters counters,
                         ObjectMapper objectMapper,
                         Clock clock) {
        this.currentUser = currentUser;
        this.consentReader = consentReader;
        this.deduplicator = deduplicator;
        this.buffer = buffer;
        this.counters = counters;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /**
     * @param name  이벤트 이름(사전의 서버 이벤트)
     * @param props 속성 이름 → 값(Java 객체). null 값은 뺀다
     * @return 버퍼에 넣었으면 true
     */
    public boolean record(String name, Map<String, Object> props) {
        CurrentUserIdProvider provider = currentUser.getIfAvailable();
        if (provider == null) {
            return false;
        }
        Optional<Long> userId = provider.currentUserId();
        if (userId.isEmpty() || !consentReader.isTrackingAllowed(userId.get())) {
            return false;
        }
        Instant now = clock.instant();
        EventDefinition definition = EventDictionary.find(name, EventSource.SERVER)
                .orElseThrow(() -> new IllegalStateException("사전에 없는 서버 이벤트: " + name));
        Map<String, JsonNode> values = new java.util.LinkedHashMap<>();
        props.forEach((k, v) -> {
            if (v != null) {
                values.put(k, objectMapper.valueToTree(v));
            }
        });
        EventDefinition.PropsCheck check = definition.checkLenient(values);
        if (!check.ok()) {
            counters.rejected(KoreaTime.dateOf(now), EventSource.SERVER, check.reason());
            return false;
        }
        String propsJson = check.props().isEmpty() ? null : objectMapper.writeValueAsString(check.props());
        String dedupKey = userId.get() + "|" + name + "|" + (propsJson == null ? "" : propsJson);
        if (!deduplicator.firstWithinWindow(dedupKey, now)) {
            return false;
        }
        buffer.offer(new RawEvent(UuidV7.next(now), name, EventSource.SERVER, userId.get(), null, null, propsJson,
                null, now, now, false, null, null));
        return true;
    }

    /** 사전 검사에서 빠진 경우를 셀 때 쓴다(Aspect 가 SpEL 을 못 풀었을 때). */
    public void countRejected(RejectReason reason) {
        counters.rejected(KoreaTime.dateOf(clock.instant()), EventSource.SERVER, reason);
    }
}
