package com.kboexchange.analytics.usage.service;

import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.event.dto.IngestDailyRow;
import com.kboexchange.analytics.event.repository.IngestDailyRepository;
import com.kboexchange.analytics.support.FakeCurrentUser;
import com.kboexchange.analytics.support.FlywayCleanMigrateConfig;
import com.kboexchange.analytics.support.TestData;
import com.kboexchange.analytics.support.TrackedProbe;
import com.kboexchange.analytics.usage.domain.TrackUsage;
import com.kboexchange.domain.global.KoreaTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.BeanInitializationException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * @TrackUsage → Aspect → 버퍼 → tb_event_raw(docs/api/analytics.md '@TrackUsage').
 * 프록시를 거친 호출만, 정상 반환일 때만, 동의 ON 인 로그인 사용자만, 10초 안 같은 것은 한 번만 남긴다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class TrackUsageTest {

    @Autowired
    private TrackedProbe probe;
    @Autowired
    private FakeCurrentUser currentUser;
    @Autowired
    private UsageEventBuffer buffer;
    @Autowired
    private UsageDeduplicator deduplicator;
    @Autowired
    private TestData data;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private IngestDailyRepository ingestDailyRepository;

    private long userId;

    @BeforeEach
    void setUp() {
        buffer.flushNow();
        deduplicator.clear();
        userId = data.user(Instant.now(), "ON");
        currentUser.set(userId);
    }

    @AfterEach
    void tearDown() {
        currentUser.set(null);
    }

    private List<Map<String, Object>> rows() {
        buffer.flushNow();
        return jdbc.sql("""
                        SELECT name, source, anon_id, screen, CAST(props AS CHAR) AS props
                        FROM tb_event_raw WHERE user_id = :u
                        """)
                .param("u", userId).query().listOfRows();
    }

    @Test
    @DisplayName("프록시를 거친 호출은 서버 이벤트 한 행으로 저장되고, 속성은 반환값과 인자에서 읽는다")
    void recordsThroughProxy() {
        probe.teamDetail("LG", "ranking");
        probe.league(7L);

        List<Map<String, Object>> rows = rows();
        assertThat(rows).hasSize(2);
        assertThat(rows).filteredOn(r -> "team_view".equals(r.get("name"))).singleElement().satisfies(row -> {
            assertThat(row.get("source")).isEqualTo("server");
            assertThat(row.get("anon_id")).isNull();
            assertThat(row.get("screen")).isNull();
            assertThat((String) row.get("props")).isEqualTo("{\"team_code\":\"LG\",\"from\":\"ranking\"}");
        });
        assertThat(rows).filteredOn(r -> "league_view".equals(r.get("name"))).extracting(r -> r.get("props"))
                .containsExactly("{\"league_id\":7}");
    }

    @Test
    @DisplayName("선택 속성이 없거나 사전 값이 아니면 그 속성만 빼고 남긴다")
    void dropsBadOptionalProp() {
        probe.teamDetail("LG", null);
        deduplicator.clear();
        probe.teamDetail("OB", "evil<script>");

        assertThat(rows()).extracting(r -> r.get("props"))
                .containsExactlyInAnyOrder("{\"team_code\":\"LG\"}", "{\"team_code\":\"OB\"}");
    }

    @Test
    @DisplayName("10초 안에 같은 사용자·이벤트·속성은 한 번만, 속성이 다르면 따로 센다")
    void deduplicatesWithinWindow() {
        probe.teamDetail("LG", "list");
        probe.teamDetail("LG", "list");
        probe.teamDetail("OB", "list");

        assertThat(rows()).hasSize(2);
    }

    @Test
    @DisplayName("로그인하지 않았거나, 동의가 OFF·없음이거나, 탈퇴했으면 남기지 않는다")
    void skipsWithoutConsent() {
        currentUser.set(null);
        probe.teamDetail("LG", "list");

        long off = data.user(Instant.now(), "OFF");
        currentUser.set(off);
        probe.teamDetail("LG", "list");

        long none = data.user(Instant.now(), null);
        currentUser.set(none);
        probe.teamDetail("LG", "list");

        long withdrawn = data.user(Instant.now(), "ON");
        data.withdraw(withdrawn, Instant.now());
        currentUser.set(withdrawn);
        probe.teamDetail("LG", "list");

        buffer.flushNow();
        for (long u : new long[]{off, none, withdrawn}) {
            assertThat(data.count("SELECT COUNT(*) FROM tb_event_raw WHERE user_id = ?", u)).isZero();
        }
        assertThat(buffer.size()).isZero();
    }

    @Test
    @DisplayName("메서드가 예외로 끝나면 남기지 않는다")
    void skipsOnException() {
        assertThatThrownBy(() -> probe.league(-1L)).isInstanceOf(IllegalArgumentException.class);

        assertThat(rows()).isEmpty();
    }

    @Test
    @DisplayName("같은 클래스 안에서 부르면 프록시를 거치지 않아 남지 않는다")
    void selfInvocationIsNotTracked() {
        probe.leagueViaSelf(3L);

        assertThat(rows()).isEmpty();
    }

    @Test
    @DisplayName("저장한 서버 이벤트 수가 그날 수집 상태(server received)에 더해진다")
    void countsReceived() {
        long before = serverReceivedToday();
        probe.teamDetail("LG", "list");
        probe.teamDetail("OB", "list");
        buffer.flushNow();

        assertThat(serverReceivedToday() - before).isEqualTo(2);
    }

    private long serverReceivedToday() {
        return ingestDailyRepository.findByDay(KoreaTime.dateOf(Instant.now())).stream()
                .filter(r -> r.source() == EventSource.SERVER)
                .mapToLong(IngestDailyRow::received).sum();
    }

    // ---- 앱 시작 검사 ----

    static class BadName {
        @TrackUsage("no_such_event")
        public void m() {
        }
    }

    static class ClientEventName {
        @TrackUsage("page_view")
        public void m() {
        }
    }

    static class BadProp {
        @TrackUsage(value = "team_view", props = @TrackUsage.Prop(name = "team", value = "#code"))
        public void m(String code) {
        }
    }

    static class BadExpression {
        @TrackUsage(value = "team_view", props = @TrackUsage.Prop(name = "team_code", value = "#code.("))
        public void m(String code) {
        }
    }

    @Test
    @DisplayName("사전에 없는 이름·클라이언트 이벤트 이름·없는 속성·읽지 못하는 식이면 앱이 뜨지 않는다")
    void startupValidation() {
        TrackUsageValidator validator = new TrackUsageValidator();
        for (Object bean : new Object[]{new BadName(), new ClientEventName(), new BadProp(), new BadExpression()}) {
            assertThatThrownBy(() -> validator.postProcessAfterInitialization(bean, "bad"))
                    .isInstanceOf(BeanInitializationException.class);
        }
        // 사용하는 빈(TrackedProbe)은 통과했으므로 이 컨텍스트가 떴다
        assertThat(validator.postProcessAfterInitialization(probe, "probe")).isSameAs(probe);
    }
}
