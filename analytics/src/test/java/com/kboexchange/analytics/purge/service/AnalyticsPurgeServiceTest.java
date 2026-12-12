package com.kboexchange.analytics.purge.service;

import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.event.repository.IngestDailyRepository;
import com.kboexchange.analytics.job.domain.JobNames;
import com.kboexchange.analytics.job.repository.JobRunRepository;
import com.kboexchange.analytics.signup.domain.SignupFunnelStep;
import com.kboexchange.analytics.signup.repository.SignupFunnelDailyRepository;
import com.kboexchange.analytics.support.FlywayCleanMigrateConfig;
import com.kboexchange.analytics.support.TestData;
import com.kboexchange.domain.global.KoreaTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static com.kboexchange.analytics.support.TestData.kst;
import static org.assertj.core.api.Assertions.assertThat;

/** 철회·탈퇴·보관 기간 삭제(docs/api/analytics.md '배치'): 다음 날 분석 테이블에 그 사람 행이 0 이어야 한다. */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class AnalyticsPurgeServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2031, 4, 10);

    @Autowired
    private AnalyticsPurgeService service;
    @Autowired
    private TestData data;
    @Autowired
    private JobRunRepository jobRunRepository;
    @Autowired
    private SignupFunnelDailyRepository funnelRepository;
    @Autowired
    private IngestDailyRepository ingestDailyRepository;

    @BeforeEach
    void setUp() {
        data.resetAll();
    }

    /** 네 테이블에 그 사람 행을 하나씩 넣는다. */
    private void fill(long userId, LocalDate day, Instant at) {
        data.event(userId, EventSource.CLIENT, "page_view", "{\"screen\":\"home\"}", at);
        data.identity(UUID.randomUUID().toString(), userId, at);
        data.daily(userId, day, true, true);
        data.teamDaily(userId, day, "LG", 1, at);
    }

    @Test
    @DisplayName("사용 통계를 끈 사람은 다음 날 04:00 삭제로 분석 테이블 네 곳이 모두 0행이 되고, 완료 시각이 남는다")
    void revokedUserHasNoRows() {
        long off = data.user(kst(TODAY.minusDays(30), 9, 0), "ON");
        long kept = data.user(kst(TODAY.minusDays(30), 9, 0), "ON");
        fill(off, TODAY.minusDays(2), kst(TODAY.minusDays(2), 10, 0));
        fill(kept, TODAY.minusDays(2), kst(TODAY.minusDays(2), 10, 0));
        data.setConsent(off, "OFF", kst(TODAY.minusDays(1), 15, 0));

        assertThat(service.purgeRevoked()).isTrue();

        assertThat(data.analyticsRows(off)).isZero();
        assertThat(data.analyticsRows(kept)).isEqualTo(4);
        assertThat(jobRunRepository.lastFinishedAt(JobNames.ANALYTICS_CONSENT_PURGE)).isPresent();
    }

    @Test
    @DisplayName("껐다가 다시 켠 사람은 다시 켜기 전 기록만 지우고 그 뒤 기록은 남긴다")
    void reEnabledUserKeepsOnlyNewRows() {
        long user = data.user(kst(TODAY.minusDays(30), 9, 0), "ON");
        Instant reOn = kst(TODAY.minusDays(1), 12, 0);
        fill(user, TODAY.minusDays(3), kst(TODAY.minusDays(3), 10, 0));
        data.event(user, EventSource.CLIENT, "page_view", "{\"screen\":\"home\"}", kst(TODAY.minusDays(1), 11, 59));
        data.setConsent(user, "ON", reOn); // OFF 를 거쳐 다시 ON: 변경 시각만 남는다
        fill(user, TODAY.minusDays(1), reOn.plus(Duration.ofMinutes(1)));

        service.purgeRevoked();

        assertThat(data.count("SELECT COUNT(*) FROM tb_event_raw WHERE user_id = ?", user)).isEqualTo(1);
        assertThat(data.count("SELECT COUNT(*) FROM tb_user_identity WHERE user_id = ?", user)).isEqualTo(1);
        assertThat(data.count("SELECT COUNT(*) FROM tb_user_daily_activity WHERE user_id = ?", user)).isEqualTo(1);
        assertThat(data.count("SELECT COUNT(*) FROM tb_user_team_daily WHERE user_id = ?", user)).isEqualTo(1);
    }

    @Test
    @DisplayName("탈퇴 다음 날 삭제: 어제 탈퇴한 사람은 0행, 오늘 탈퇴한 사람은 다음 날까지 남는다. 계정이 없는 ID 행도 지운다")
    void withdrawnNextDay() {
        Instant now = kst(TODAY, 3, 30);
        long yesterday = data.user(kst(TODAY.minusDays(30), 9, 0), "ON");
        long today = data.user(kst(TODAY.minusDays(30), 9, 0), "ON");
        fill(yesterday, TODAY.minusDays(2), kst(TODAY.minusDays(2), 10, 0));
        fill(today, TODAY.minusDays(2), kst(TODAY.minusDays(2), 10, 0));
        data.withdraw(yesterday, kst(TODAY.minusDays(1), 23, 59));
        data.withdraw(today, kst(TODAY, 0, 1));
        long orphan = 900_000_000L + (System.nanoTime() % 1000);
        data.event(orphan, EventSource.SERVER, "team_view", "{\"team_code\":\"LG\"}", kst(TODAY.minusDays(2), 10, 0));

        service.purgeWithdrawn(now);

        assertThat(data.analyticsRows(yesterday)).isZero();
        assertThat(data.analyticsRows(today)).isEqualTo(4);
        assertThat(data.analyticsRows(orphan)).isZero();

        service.purgeWithdrawn(kst(TODAY.plusDays(1), 3, 30));
        assertThat(data.analyticsRows(today)).isZero();
    }

    @Test
    @DisplayName("보관 기간: 원본은 받은 지 90일, 가입 전 이탈·수집 상태 개수는 1년이 지나면 지운다")
    void retention() {
        Instant now = kst(TODAY, 4, 50);
        long user = data.user(kst(TODAY.minusDays(200), 9, 0), "ON");
        for (int i = 0; i < 3; i++) {
            data.event(user, EventSource.CLIENT, "page_view", "{\"screen\":\"home\"}", now.minus(Duration.ofDays(91)));
        }
        data.event(user, EventSource.CLIENT, "page_view", "{\"screen\":\"home\"}", now.minus(Duration.ofDays(89)));
        LocalDate oldDay = KoreaTime.dateOf(now).minusYears(1).minusDays(1);
        LocalDate keptDay = KoreaTime.dateOf(now).minusYears(1);
        funnelRepository.increment(oldDay, SignupFunnelStep.SIGNUP_START, SignupFunnelDailyRepository.NO_REASON);
        funnelRepository.increment(keptDay, SignupFunnelStep.SIGNUP_START, SignupFunnelDailyRepository.NO_REASON);
        ingestDailyRepository.add(oldDay, EventSource.SERVER, 5, 0, 0, Map.of());
        ingestDailyRepository.add(keptDay, EventSource.SERVER, 5, 0, 0, Map.of());

        assertThat(service.purgeExpired(now)).isTrue();

        assertThat(data.count("SELECT COUNT(*) FROM tb_event_raw WHERE user_id = ?", user)).isEqualTo(1);
        assertThat(data.count("SELECT COUNT(*) FROM tb_signup_funnel_daily")).isEqualTo(1);
        assertThat(data.count("SELECT COUNT(*) FROM tb_analytics_ingest_daily")).isEqualTo(1);
        assertThat(funnelRepository.count(keptDay, SignupFunnelStep.SIGNUP_START)).contains(1);
    }
}
