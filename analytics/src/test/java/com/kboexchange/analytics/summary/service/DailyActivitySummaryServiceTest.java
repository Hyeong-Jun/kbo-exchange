package com.kboexchange.analytics.summary.service;

import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.job.domain.JobNames;
import com.kboexchange.analytics.job.repository.JobRunRepository;
import com.kboexchange.analytics.support.FlywayCleanMigrateConfig;
import com.kboexchange.analytics.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.kboexchange.analytics.support.TestData.kst;
import static org.assertj.core.api.Assertions.assertThat;

/** 일간 요약 배치(docs/analytics-design.md '테스트': 한국 날짜 경계, 늦게 온 이벤트, 동시 실행, 동의 기준). */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class DailyActivitySummaryServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2031, 4, 10);
    private static final Instant NOW = kst(TODAY, 4, 30);

    @Autowired
    private DailyActivitySummaryService service;
    @Autowired
    private TestData data;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private JobRunRepository jobRunRepository;

    private long userId;

    @BeforeEach
    void setUp() {
        data.resetAll();
        userId = data.user(kst(TODAY.minusDays(30), 9, 0), "ON");
    }

    private Map<String, Object> dailyRow(long user, LocalDate day) {
        return jdbc.sql("""
                        SELECT events, CAST(features AS CHAR) AS features, has_server_activity, has_user_activity
                        FROM tb_user_daily_activity WHERE user_id = :u AND kst_day = :d
                        """)
                .param("u", user).param("d", day)
                .query().singleRow();
    }

    private long dailyCount(long user) {
        return data.count("SELECT COUNT(*) FROM tb_user_daily_activity WHERE user_id = ?", user);
    }

    @Test
    @DisplayName("한국 시각 23:59 와 00:01 이벤트는 서로 다른 날로 나뉜다")
    void splitsByKoreanDate() {
        LocalDate d = TODAY.minusDays(2);
        data.event(userId, EventSource.SERVER, "team_view", "{\"team_code\":\"LG\"}", kst(d, 23, 59));
        data.event(userId, EventSource.CLIENT, "page_view", "{\"screen\":\"home\"}", kst(d.plusDays(1), 0, 1));

        assertThat(service.run(NOW)).isTrue();

        Map<String, Object> first = dailyRow(userId, d);
        assertThat(((Number) first.get("events")).intValue()).isEqualTo(1);
        assertThat((String) first.get("features")).isEqualTo("{\"team_view\":1}");
        assertThat(first.get("has_server_activity")).isEqualTo(true);
        assertThat(first.get("has_user_activity")).isEqualTo(true);
        Map<String, Object> second = dailyRow(userId, d.plusDays(1));
        assertThat((String) second.get("features")).isEqualTo("{\"page_view:home\":1}");
        assertThat(second.get("has_server_activity")).isEqualTo(false);
        assertThat(second.get("has_user_activity")).isEqualTo(true);
        assertThat(data.count("SELECT views FROM tb_user_team_daily WHERE user_id = ? AND team_code = 'LG'", userId))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("이틀 늦게 온 이벤트는 다음 요약에 들어가고, 사흘이 넘은 것(late)은 빠진다")
    void lateEvents() {
        LocalDate d = TODAY.minusDays(3);
        // 이틀 뒤에 받음: late 아님 → 오늘 요약이 사흘 전을 다시 만들면서 들어간다
        data.event(userId, EventSource.CLIENT, "page_view", "{\"screen\":\"market\"}", kst(d, 12, 0),
                kst(d.plusDays(2), 12, 0), false);
        // 나흘 뒤에 받음: late → 빠진다
        data.event(userId, EventSource.CLIENT, "page_view", "{\"screen\":\"home\"}", kst(d, 13, 0),
                kst(d.plusDays(4), 13, 0), true);

        service.run(NOW);

        assertThat((String) dailyRow(userId, d).get("features")).isEqualTo("{\"page_view:market\":1}");
        // late 이벤트만 있는 날은 다시 만들어도 행이 생기지 않는다
        LocalDate older = TODAY.minusDays(5);
        data.event(userId, EventSource.CLIENT, "page_view", "{\"screen\":\"home\"}", kst(older, 13, 0),
                kst(TODAY.minusDays(1), 13, 0), true);
        assertThat(service.rebuild(older)).isZero();
    }

    @Test
    @DisplayName("두 번 돌려도, 동시에 두 번 돌려도 행이 겹치지 않는다")
    void idempotentAndExclusive() throws Exception {
        LocalDate d = TODAY.minusDays(1);
        data.event(userId, EventSource.SERVER, "team_view", "{\"team_code\":\"LG\"}", kst(d, 10, 0));
        data.event(userId, EventSource.SERVER, "team_view", "{\"team_code\":\"LG\"}", kst(d, 11, 0));

        assertThat(service.run(NOW)).isTrue();
        assertThat(service.run(NOW)).isTrue();
        assertThat(dailyCount(userId)).isEqualTo(1);
        assertThat(((Number) dailyRow(userId, d).get("events")).intValue()).isEqualTo(2);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            Callable<Boolean> task = () -> {
                start.await();
                return service.run(NOW);
            };
            List<Future<Boolean>> results = List.of(pool.submit(task), pool.submit(task));
            start.countDown();
            for (Future<Boolean> f : results) {
                f.get();
            }
        } finally {
            pool.shutdown();
        }
        assertThat(dailyCount(userId)).isEqualTo(1);
        assertThat(data.count("SELECT views FROM tb_user_team_daily WHERE user_id = ?", userId)).isEqualTo(2);
    }

    @Test
    @DisplayName("다른 실행이 잠금을 잡고 있으면 건너뛴다")
    void skipsWhileLocked() {
        data.event(userId, EventSource.SERVER, "team_view", "{\"team_code\":\"LG\"}", kst(TODAY.minusDays(1), 10, 0));
        // 잠금은 실제 시계로 잡는다(JobRunner 가 Clock 빈을 쓴다)
        Instant realNow = Instant.now();
        assertThat(jobRunRepository.tryLock(JobNames.DAILY_ACTIVITY_SUMMARY, "other-server", realNow,
                realNow.plus(Duration.ofMinutes(30)))).isTrue();

        assertThat(service.run(NOW)).isFalse();
        assertThat(dailyCount(userId)).isZero();

        // 잠금 시간이 지나면 다시 잡을 수 있다(죽은 실행이 잠금을 쥐고 있는 경우)
        jdbc.sql("UPDATE tb_job_runs SET locked_until = :t WHERE job_name = :job")
                .param("t", java.time.LocalDateTime.ofInstant(realNow.minusSeconds(1), java.time.ZoneOffset.UTC))
                .param("job", JobNames.DAILY_ACTIVITY_SUMMARY).update();
        assertThat(service.run(NOW)).isTrue();
        assertThat(dailyCount(userId)).isEqualTo(1);
    }

    @Test
    @DisplayName("지금 동의가 ON 이고 켠 뒤에 받은 이벤트만 센다. OFF·탈퇴자는 행이 없다")
    void onlyConsentedActivity() {
        LocalDate d = TODAY.minusDays(1);
        long off = data.user(kst(TODAY.minusDays(30), 9, 0), "OFF");
        long withdrawn = data.user(kst(TODAY.minusDays(30), 9, 0), "ON");
        data.withdraw(withdrawn, kst(d, 20, 0));
        long reOn = data.user(kst(TODAY.minusDays(30), 9, 0), "ON", kst(d, 12, 0), false);
        for (long u : new long[]{off, withdrawn, reOn}) {
            data.event(u, EventSource.SERVER, "team_view", "{\"team_code\":\"LG\"}", kst(d, 10, 0));
        }
        data.event(reOn, EventSource.SERVER, "team_view", "{\"team_code\":\"OB\"}", kst(d, 13, 0));

        service.run(NOW);

        assertThat(dailyCount(off)).isZero();
        assertThat(dailyCount(withdrawn)).isZero();
        assertThat(((Number) dailyRow(reOn, d).get("events")).intValue()).isEqualTo(1);
        assertThat(data.count("SELECT COUNT(*) FROM tb_user_team_daily WHERE user_id = ? AND team_code = 'LG'", reOn))
                .isZero();
    }

    @Test
    @DisplayName("이벤트가 없어도 주문·리그 참여가 있으면 서버 활동과 사용자 활동이 참이다")
    void businessActivityCounts() {
        LocalDate d = TODAY.minusDays(1);
        long league = data.league(userId, kst(d, 9, 0));
        long member = data.member(league, userId, "OWNER", kst(d, 9, 0));
        data.order(league, userId, member, 1, "BUY", 1, 10000, "REJECTED", kst(d, 10, 0));

        service.run(NOW);

        Map<String, Object> row = dailyRow(userId, d);
        assertThat(((Number) row.get("events")).intValue()).isZero();
        assertThat((String) row.get("features")).isEqualTo("{}");
        assertThat(row.get("has_server_activity")).isEqualTo(true);
        assertThat(row.get("has_user_activity")).isEqualTo(true);
    }
}
