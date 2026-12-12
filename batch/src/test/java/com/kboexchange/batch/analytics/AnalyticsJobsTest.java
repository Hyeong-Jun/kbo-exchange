package com.kboexchange.batch.analytics;

import com.kboexchange.batch.user.WithdrawnUserPurgeJob;
import com.kboexchange.domain.global.KoreaTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 분석 배치 네 개(docs/api/analytics.md '배치')를 실제 시계로 한 번씩 돌린다.
 * 탈퇴 다음 날 삭제(03:30)가 분석 행까지 지우는지, 철회 삭제(04:00)·일간 요약(04:30)·보관 기간 삭제(04:50)가 도는지 본다.
 */
@SpringBootTest
@ActiveProfiles("test")
class AnalyticsJobsTest {

    private static final List<String> ANALYTICS_TABLES =
            List.of("tb_event_raw", "tb_user_identity", "tb_user_daily_activity", "tb_user_team_daily");

    @Autowired
    private WithdrawnUserPurgeJob withdrawnUserPurgeJob;
    @Autowired
    private AnalyticsConsentPurgeJob consentPurgeJob;
    @Autowired
    private DailyActivitySummaryJob summaryJob;
    @Autowired
    private AnalyticsRetentionJob retentionJob;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;

    private final List<Long> userIds = new ArrayList<>();

    @BeforeEach
    void unlock() {
        jdbc.sql("UPDATE tb_job_runs SET locked_until = NULL, locked_by = NULL").update();
    }

    @AfterEach
    void cleanUp() {
        for (Long id : userIds) {
            for (String table : ANALYTICS_TABLES) {
                jdbc.sql("DELETE FROM " + table + " WHERE user_id = :id").param("id", id).update();
            }
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", id).update();
        }
    }

    private static LocalDateTime db(Instant t) {
        return LocalDateTime.ofInstant(t, ZoneOffset.UTC);
    }

    private long user(String consent, Instant changedAt) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO tb_users (kakao_id, is_internal, created_at) VALUES (:k, FALSE, :t)")
                .param("k", "test-" + UUID.randomUUID()).param("t", db(clock.instant().minus(Duration.ofDays(30))))
                .update(key);
        long id = Objects.requireNonNull(key.getKey()).longValue();
        userIds.add(id);
        jdbc.sql("INSERT INTO tb_analytics_consent (user_id, state, changed_at) VALUES (:id, :s, :t)")
                .param("id", id).param("s", consent).param("t", db(changedAt)).update();
        return id;
    }

    /** 네 테이블에 한 행씩. 원본은 받은 시각 = 발생 시각. */
    private void rows(long userId, Instant at) {
        LocalDate day = KoreaTime.dateOf(at);
        jdbc.sql("""
                        INSERT INTO tb_event_raw (event_id, name, source, user_id, props, event_ts, received_at)
                        VALUES (:id, 'team_view', 'server', :u, '{"team_code":"LG"}', :t, :t)
                        """)
                .param("id", UUID.randomUUID().toString()).param("u", userId).param("t", db(at)).update();
        jdbc.sql("INSERT INTO tb_user_identity (anon_id, user_id, linked_at) VALUES (:a, :u, :t)")
                .param("a", UUID.randomUUID().toString()).param("u", userId).param("t", db(at)).update();
        jdbc.sql("""
                        INSERT INTO tb_user_daily_activity (user_id, kst_day, events, features, has_server_activity, has_user_activity)
                        VALUES (:u, :d, 1, '{}', TRUE, TRUE)
                        """)
                .param("u", userId).param("d", day).update();
        jdbc.sql("INSERT INTO tb_user_team_daily (user_id, kst_day, team_code, views, last_viewed_at) VALUES (:u, :d, 'LG', 1, :t)")
                .param("u", userId).param("d", day).param("t", db(at)).update();
    }

    private long analyticsRows(long userId) {
        long total = 0;
        for (String table : ANALYTICS_TABLES) {
            total += jdbc.sql("SELECT COUNT(*) FROM " + table + " WHERE user_id = :id").param("id", userId)
                    .query(Long.class).single();
        }
        return total;
    }

    @Test
    @DisplayName("탈퇴 다음 날 삭제는 분석 테이블 네 곳과 계정 행을 함께 지운다")
    void withdrawnUserPurgeAlsoRemovesAnalytics() {
        Instant now = clock.instant();
        long user = user("ON", now.minus(Duration.ofDays(30)));
        rows(user, now.minus(Duration.ofDays(3)));
        jdbc.sql("UPDATE tb_users SET withdrawn_at = :t WHERE id = :id")
                .param("t", db(now.minus(Duration.ofDays(2)))).param("id", user).update();

        withdrawnUserPurgeJob.purge();

        assertThat(analyticsRows(user)).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_users WHERE id = :id").param("id", user).query(Long.class).single())
                .isZero();
    }

    @Test
    @DisplayName("철회 삭제는 OFF 사용자의 분석 행을 0 으로 만들고 완료 시각을 남긴다")
    void consentPurge() {
        Instant now = clock.instant();
        long off = user("OFF", now.minus(Duration.ofHours(5)));
        rows(off, now.minus(Duration.ofDays(2)));

        consentPurgeJob.purge();

        assertThat(analyticsRows(off)).isZero();
        assertThat(jdbc.sql("SELECT last_finished_at FROM tb_job_runs WHERE job_name = 'ANALYTICS_CONSENT_PURGE'")
                .query(LocalDateTime.class).single()).isNotNull();
    }

    @Test
    @DisplayName("일간 요약은 어제 원본으로 요약 행을 만들고, 보관 기간 삭제는 90일 지난 원본을 지운다")
    void summaryAndRetention() {
        Instant now = clock.instant();
        long user = user("ON", now.minus(Duration.ofDays(200)));
        Instant yesterdayNoon = KoreaTime.dateOf(now).minusDays(1).atTime(12, 0).atZone(KoreaTime.KST).toInstant();
        jdbc.sql("""
                        INSERT INTO tb_event_raw (event_id, name, source, user_id, props, event_ts, received_at)
                        VALUES (:id, 'ranking_view', 'server', :u, '{"scope":"league"}', :t, :t)
                        """)
                .param("id", UUID.randomUUID().toString()).param("u", user).param("t", db(yesterdayNoon)).update();
        jdbc.sql("""
                        INSERT INTO tb_event_raw (event_id, name, source, user_id, props, event_ts, received_at)
                        VALUES (:id, 'ranking_view', 'server', :u, '{"scope":"league"}', :t, :t)
                        """)
                .param("id", UUID.randomUUID().toString()).param("u", user).param("t", db(now.minus(Duration.ofDays(91))))
                .update();

        summaryJob.summarize();
        retentionJob.purge();

        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_user_daily_activity WHERE user_id = :u AND kst_day = :d")
                .param("u", user).param("d", KoreaTime.dateOf(yesterdayNoon)).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_event_raw WHERE user_id = :u").param("u", user)
                .query(Long.class).single()).isEqualTo(1);
    }
}
