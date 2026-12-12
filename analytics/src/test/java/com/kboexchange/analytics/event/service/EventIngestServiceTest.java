package com.kboexchange.analytics.event.service;

import com.kboexchange.analytics.event.domain.RejectReason;
import com.kboexchange.analytics.event.dto.IngestDailyRow;
import com.kboexchange.analytics.event.dto.IngestResult;
import com.kboexchange.analytics.event.repository.IngestDailyRepository;
import com.kboexchange.analytics.support.FlywayCleanMigrateConfig;
import com.kboexchange.analytics.support.TestData;
import com.kboexchange.analytics.usage.service.UsageEventBuffer;
import com.kboexchange.domain.global.KoreaTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 수집 API 의 검사·저장 규칙(docs/api/analytics.md '수집 API', docs/analytics-design.md '테스트')을 실제 DB 에서 본다. */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class EventIngestServiceTest {

    private static final Instant NOW = Instant.parse("2031-04-05T03:00:00Z");

    @Autowired
    private EventIngestService ingestService;
    @Autowired
    private TestData data;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private UsageEventBuffer buffer;
    @Autowired
    private IngestDailyRepository ingestDailyRepository;

    private long userId;

    @BeforeEach
    void setUp() {
        buffer.flushNow(); // 앞 테스트의 카운터를 비운다
        userId = data.user(NOW.minus(Duration.ofDays(30)), "ON");
    }

    private static String uuid() {
        return UUID.randomUUID().toString();
    }

    private static String pageView(String eventId, String anonId, String clientTs, boolean preLogin) {
        return """
                {"eventId":"%s","name":"page_view","anonId":"%s","screen":"home","clientTs":"%s",
                 "props":{"screen":"home"},"appVersion":"0.1.0","platform":"web","preLogin":%s}
                """.formatted(eventId, anonId, clientTs, preLogin);
    }

    private static byte[] batch(String sentAt, List<String> events) {
        return ("{\"sentAt\":\"" + sentAt + "\",\"events\":[" + String.join(",", events) + "]}")
                .getBytes(StandardCharsets.UTF_8);
    }

    private long rows(String eventId) {
        return jdbc.sql("SELECT COUNT(*) FROM tb_event_raw WHERE event_id = :id").param("id", eventId)
                .query(Long.class).single();
    }

    @Test
    @DisplayName("같은 event_id 가 다른 수신 시각으로 두 번 와도 한 행만 남고, 두 번 다 accepted 로 센다")
    void duplicateEventIdStoredOnce() {
        String eventId = uuid();
        String anon = uuid();
        byte[] body = batch(NOW.toString(), List.of(pageView(eventId, anon, NOW.toString(), false)));

        IngestResult first = ingestService.ingest(userId, body, NOW);
        IngestResult second = ingestService.ingest(userId, body, NOW.plusSeconds(40));

        assertThat(first.accepted()).isEqualTo(1);
        assertThat(second.accepted()).isEqualTo(1);
        assertThat(second.consent()).isEqualTo("ON");
        assertThat(rows(eventId)).isEqualTo(1);
        LocalDateTime received = jdbc.sql("SELECT received_at FROM tb_event_raw WHERE event_id = :id")
                .param("id", eventId).query(LocalDateTime.class).single();
        assertThat(received.toInstant(ZoneOffset.UTC)).isEqualTo(NOW); // 첫 저장이 그대로
    }

    @Test
    @DisplayName("50개 묶음에 사전에 없는 이벤트·너무 긴 값·형식 오류가 섞여도 그것만 거부되고 나머지는 저장된다")
    void mixedBatchRejectsOnlyBadEvents() {
        String anon = uuid();
        List<String> events = new ArrayList<>();
        List<String> goodIds = new ArrayList<>();
        for (int i = 0; i < 45; i++) {
            String id = uuid();
            goodIds.add(id);
            events.add(pageView(id, anon, NOW.toString(), false));
        }
        String unknown = uuid();
        events.add("{\"eventId\":\"" + unknown + "\",\"name\":\"push_open\",\"clientTs\":\"" + NOW + "\"}");
        String serverName = uuid();
        events.add("{\"eventId\":\"" + serverName + "\",\"name\":\"team_view\",\"clientTs\":\"" + NOW
                + "\",\"props\":{\"team_code\":\"LG\"}}");
        String tooLong = uuid();
        events.add("{\"eventId\":\"" + tooLong + "\",\"name\":\"menu_click\",\"clientTs\":\"" + NOW
                + "\",\"props\":{\"menu\":\"sort\",\"target\":\"" + "a".repeat(31) + "\"}}");
        String badTime = uuid();
        events.add("{\"eventId\":\"" + badTime + "\",\"name\":\"page_view\",\"clientTs\":\"어제\",\"props\":{\"screen\":\"home\"}}");
        events.add("\"이벤트가 아님\"");

        IngestResult result = ingestService.ingest(userId, batch(NOW.toString(), events), NOW);

        assertThat(result.accepted()).isEqualTo(45);
        assertThat(result.rejected()).extracting(IngestResult.Rejected::eventId, IngestResult.Rejected::reason)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(unknown, "UNKNOWN_EVENT"),
                        org.assertj.core.groups.Tuple.tuple(serverName, "UNKNOWN_EVENT"),
                        org.assertj.core.groups.Tuple.tuple(tooLong, "TOO_LONG"),
                        org.assertj.core.groups.Tuple.tuple(badTime, "INVALID_FORMAT"),
                        org.assertj.core.groups.Tuple.tuple(null, "INVALID_FORMAT"));
        goodIds.forEach(id -> assertThat(rows(id)).isEqualTo(1));
        assertThat(rows(unknown) + rows(serverName) + rows(tooLong) + rows(badTime)).isZero();
    }

    @Test
    @DisplayName("사전에 없는 속성·빠진 필수 속성·허용하지 않는 값은 INVALID_PROPS")
    void invalidProps() {
        String extra = uuid();
        String missing = uuid();
        String badValue = uuid();
        String badTarget = uuid();
        List<String> events = List.of(
                "{\"eventId\":\"" + extra + "\",\"name\":\"page_view\",\"clientTs\":\"" + NOW
                        + "\",\"props\":{\"screen\":\"home\",\"user_id\":3}}",
                "{\"eventId\":\"" + missing + "\",\"name\":\"invite_share\",\"clientTs\":\"" + NOW
                        + "\",\"props\":{\"league_id\":1,\"channel\":\"copy\"}}",
                "{\"eventId\":\"" + badValue + "\",\"name\":\"season_share\",\"clientTs\":\"" + NOW
                        + "\",\"props\":{\"method\":\"email\",\"season\":2031,\"mid_season\":false}}",
                "{\"eventId\":\"" + badTarget + "\",\"name\":\"menu_click\",\"clientTs\":\"" + NOW
                        + "\",\"props\":{\"menu\":\"tab\",\"target\":\"settings\"}}");

        IngestResult result = ingestService.ingest(userId, batch(NOW.toString(), events), NOW);

        assertThat(result.accepted()).isZero();
        assertThat(result.rejected()).extracting(IngestResult.Rejected::reason).containsOnly("INVALID_PROPS");
    }

    @Test
    @DisplayName("묶음 전체가 틀리면(51개, 64KB 넘음, JSON 아님, sentAt 없음) 아무것도 저장하지 않는다")
    void invalidBatch() {
        String anon = uuid();
        List<String> fiftyOne = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            String id = uuid();
            ids.add(id);
            fiftyOne.add(pageView(id, anon, NOW.toString(), false));
        }
        assertThatThrownBy(() -> ingestService.ingest(userId, batch(NOW.toString(), fiftyOne), NOW))
                .isInstanceOf(InvalidEventBatchException.class);
        ids.forEach(id -> assertThat(rows(id)).isZero());

        byte[] huge = ("{\"sentAt\":\"" + NOW + "\",\"events\":[],\"pad\":\"" + "x".repeat(70_000) + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> ingestService.ingest(userId, huge, NOW)).isInstanceOf(InvalidEventBatchException.class);
        assertThatThrownBy(() -> ingestService.ingest(userId, "not json".getBytes(StandardCharsets.UTF_8), NOW))
                .isInstanceOf(InvalidEventBatchException.class);
        assertThatThrownBy(() -> ingestService.ingest(userId, "{\"events\":[]}".getBytes(StandardCharsets.UTF_8), NOW))
                .isInstanceOf(InvalidEventBatchException.class);
    }

    @Test
    @DisplayName("본문의 user_id·userId 는 무시되고 세션 사용자로 저장된다")
    void bodyUserIdIgnored() {
        long other = data.user(NOW.minus(Duration.ofDays(3)), "ON");
        String eventId = uuid();
        String body = "{\"sentAt\":\"" + NOW + "\",\"user_id\":" + other + ",\"userId\":" + other + ",\"events\":[{\"eventId\":\""
                + eventId + "\",\"name\":\"page_view\",\"userId\":" + other + ",\"user_id\":" + other
                + ",\"clientTs\":\"" + NOW + "\",\"props\":{\"screen\":\"market\"}}]}";

        IngestResult result = ingestService.ingest(userId, body.getBytes(StandardCharsets.UTF_8), NOW);

        assertThat(result.accepted()).isEqualTo(1);
        Long stored = jdbc.sql("SELECT user_id FROM tb_event_raw WHERE event_id = :id").param("id", eventId)
                .query(Long.class).single();
        assertThat(stored).isEqualTo(userId);
    }

    @Test
    @DisplayName("사용 통계가 OFF 면 아무것도 저장하지 않고 consent=OFF 를 돌려준다(동의 행이 없어도 OFF)")
    void consentOffStoresNothing() {
        long off = data.user(NOW.minus(Duration.ofDays(1)), "OFF");
        long none = data.user(NOW.minus(Duration.ofDays(1)), null);
        String eventId = uuid();
        byte[] body = batch(NOW.toString(), List.of(pageView(eventId, uuid(), NOW.toString(), false)));

        assertThat(ingestService.ingest(off, body, NOW)).isEqualTo(new IngestResult(0, List.of(), "OFF"));
        assertThat(ingestService.ingest(none, body, NOW)).isEqualTo(new IngestResult(0, List.of(), "OFF"));
        assertThat(rows(eventId)).isZero();
    }

    @Test
    @DisplayName("한 기기에서 두 계정이 로그인해도 로그인 전 기록은 처음 계정에만 붙는다")
    void preLoginEventsBelongToFirstAccountOnly() {
        long second = data.user(NOW.minus(Duration.ofDays(2)), "ON");
        String anon = uuid();
        String firstPre = uuid();
        String secondPre = uuid();
        String secondAfterLogin = uuid();

        IngestResult a = ingestService.ingest(userId,
                batch(NOW.toString(), List.of(pageView(firstPre, anon, NOW.toString(), true))), NOW);
        IngestResult b = ingestService.ingest(second, batch(NOW.toString(), List.of(
                pageView(secondPre, anon, NOW.toString(), true),
                pageView(secondAfterLogin, anon, NOW.toString(), false))), NOW.plusSeconds(60));

        assertThat(a.accepted()).isEqualTo(1);
        assertThat(b.accepted()).isEqualTo(1);
        assertThat(b.rejected()).containsExactly(new IngestResult.Rejected(secondPre, "OTHER_USER_DEVICE"));
        assertThat(rows(firstPre)).isEqualTo(1);
        assertThat(rows(secondPre)).isZero();
        assertThat(rows(secondAfterLogin)).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_user_identity WHERE anon_id = :a").param("a", anon)
                .query(Long.class).single()).isEqualTo(2);
    }

    @Test
    @DisplayName("시각 보정: event_ts = clientTs + (받은 시각 − sentAt), 미래는 받은 시각, 사흘 넘게 늦으면 late")
    void clockCorrectionAndLate() {
        // 기기 시계가 5분 느리다: sentAt 이 받은 시각보다 5분 앞.
        Instant sentAt = NOW.minus(Duration.ofMinutes(5));
        String normal = uuid();
        String future = uuid();
        String twoDays = uuid();
        String fourDays = uuid();
        String anon = uuid();
        IngestResult result = ingestService.ingest(userId, batch(sentAt.toString(), List.of(
                pageView(normal, anon, sentAt.minusSeconds(30).toString(), false),
                pageView(future, anon, sentAt.plus(Duration.ofHours(1)).toString(), false),
                pageView(twoDays, anon, sentAt.minus(Duration.ofDays(2)).toString(), false),
                pageView(fourDays, anon, sentAt.minus(Duration.ofDays(4)).toString(), false))), NOW);

        assertThat(result.accepted()).isEqualTo(4);
        assertThat(eventTs(normal)).isEqualTo(NOW.minusSeconds(30));
        assertThat(eventTs(future)).isEqualTo(NOW);
        assertThat(eventTs(twoDays)).isEqualTo(NOW.minus(Duration.ofDays(2)));
        assertThat(late(twoDays)).isFalse();
        assertThat(late(fourDays)).isTrue();
    }

    @Test
    @DisplayName("받은 수·이유별 거부 수·늦게 온 수를 출처(client)별로 세다가 버퍼 저장 때 tb_analytics_ingest_daily 에 더한다")
    void ingestCountersAreFlushedWithBuffer() {
        Instant at = Instant.parse("2031-06-10T01:00:00Z");
        String anon = uuid();
        ingestService.ingest(userId, batch(at.toString(), List.of(
                pageView(uuid(), anon, at.toString(), false),
                pageView(uuid(), anon, at.minus(Duration.ofDays(5)).toString(), false),
                "{\"eventId\":\"" + uuid() + "\",\"name\":\"nope\",\"clientTs\":\"" + at + "\"}")), at);
        ingestService.ingest(userId, batch(at.toString(), List.of(
                "{\"eventId\":\"" + uuid() + "\",\"name\":\"nope\",\"clientTs\":\"" + at + "\"}")), at);

        buffer.flushNow();

        List<IngestDailyRow> rows = ingestDailyRepository.findByDay(KoreaTime.dateOf(at));
        assertThat(rows).hasSize(1);
        IngestDailyRow client = rows.get(0);
        assertThat(client.received()).isEqualTo(2);
        assertThat(client.late()).isEqualTo(1);
        assertThat(client.rejected()).isEqualTo(Map.of(RejectReason.UNKNOWN_EVENT.name(), 2L));

        // 한 번 더 더하면 JSON 안의 같은 키에 더해진다.
        ingestService.ingest(userId, batch(at.toString(), List.of(
                "{\"eventId\":\"" + uuid() + "\",\"name\":\"nope\",\"clientTs\":\"" + at + "\"}",
                "{\"eventId\":\"bad\",\"name\":\"page_view\",\"clientTs\":\"" + at + "\"}")), at);
        buffer.flushNow();
        IngestDailyRow again = ingestDailyRepository.findByDay(KoreaTime.dateOf(at)).get(0);
        assertThat(again.rejected()).isEqualTo(Map.of("UNKNOWN_EVENT", 3L, "INVALID_FORMAT", 1L));
    }

    private Instant eventTs(String eventId) {
        return jdbc.sql("SELECT event_ts FROM tb_event_raw WHERE event_id = :id").param("id", eventId)
                .query(LocalDateTime.class).single().toInstant(ZoneOffset.UTC);
    }

    private boolean late(String eventId) {
        return jdbc.sql("SELECT late FROM tb_event_raw WHERE event_id = :id").param("id", eventId)
                .query(Boolean.class).single();
    }
}
