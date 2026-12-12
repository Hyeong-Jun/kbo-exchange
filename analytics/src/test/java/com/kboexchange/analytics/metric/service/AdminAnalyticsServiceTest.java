package com.kboexchange.analytics.metric.service;

import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.event.domain.RejectReason;
import com.kboexchange.analytics.event.repository.IngestDailyRepository;
import com.kboexchange.analytics.metric.domain.MetricRange;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.FeatureUsage;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.FunnelStep;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.GameDayPoint;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.RetentionCell;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.RetentionRow;
import com.kboexchange.analytics.signup.domain.SignupFunnelStep;
import com.kboexchange.analytics.signup.repository.SignupFunnelDailyRepository;
import com.kboexchange.analytics.support.FlywayCleanMigrateConfig;
import com.kboexchange.analytics.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static com.kboexchange.analytics.support.TestData.kst;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * ADM-01 지표를 손으로 센 값과 맞춘다(docs/analytics-design.md '테스트').
 *
 * <p>오늘은 2031-06-02(월), 어제는 2031-06-01(일)이라 집계 끝 주 = 어제까지다. 12주 범위는 2031-03-10(월)부터.
 * 사용자는 모두 가짜 ID 이고, 지표가 전체 숫자를 보므로 테스트마다 업무·분석 테이블을 비운다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class AdminAnalyticsServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2031, 6, 2);
    private static final LocalDate Y = TODAY.minusDays(1);
    private static final Instant NOW = kst(TODAY, 6, 0);
    /** 퍼널·리텐션 코호트: 2031-04-21(월). 가입 + 34일 = 어제 - 7일이라 4주 칸이 모두 끝났다. */
    private static final LocalDate M = Y.minusDays(41);

    @Autowired
    private AdminAnalyticsService service;
    @Autowired
    private TestData data;
    @Autowired
    private SignupFunnelDailyRepository funnelRepository;
    @Autowired
    private IngestDailyRepository ingestRepository;

    @BeforeEach
    void setUp() {
        data.resetAll();
        service.clearCache();
        data.summaryFinishedAt(kst(TODAY, 4, 40));
    }

    /**
     * 가입 2031-04-21 10:00 KST 의 다섯 명.
     * <ul>
     *   <li>A: 1시간 뒤 리그(방장), 2시간 뒤·하루 뒤 매수 → 정산 때 보유</li>
     *   <li>B: 참여, 2주 매수 뒤 하루 뒤 전부 매도 → 정산 때 보유 없음</li>
     *   <li>C: 참여, 거절 1건, 정산 뒤(가입 5일 뒤) 첫 체결</li>
     *   <li>D: 8일째에 참여(7일 창 밖)</li>
     *   <li>E: 아무것도 안 함</li>
     * </ul>
     * 정산은 가입 3일째 22:00 한 번. 활성일: A M+7·14·21·28, B M+7·14, C M+8, D M+8(참여)·M+30.
     */
    private void fiveUserCohort(boolean withNoise) {
        Instant s = kst(M, 10, 0);
        long a = data.user(s, "ON");
        long b = data.user(s.plusSeconds(60), "ON");
        long c = data.user(s.plusSeconds(120), "ON");
        long d = data.user(s.plusSeconds(180), "ON");
        data.user(s.plusSeconds(240), "ON"); // E
        long league = data.league(a, s);
        long ma = data.member(league, a, "OWNER", s.plus(Duration.ofHours(1)));
        long mb = data.member(league, b, "MEMBER", s.plus(Duration.ofHours(1)));
        long mc = data.member(league, c, "MEMBER", s.plus(Duration.ofHours(1)));
        data.order(league, a, ma, 1, "BUY", 1, 10000, "FILLED", s.plus(Duration.ofHours(2)));
        data.order(league, a, ma, 1, "BUY", 1, 10000, "FILLED", s.plus(Duration.ofDays(1)));
        data.order(league, b, mb, 1, "BUY", 2, 10000, "FILLED", s.plus(Duration.ofHours(2)));
        data.order(league, b, mb, 1, "SELL", 2, 10000, "FILLED", s.plus(Duration.ofDays(1)));
        data.order(league, c, mc, 2, "BUY", 1, 10000, "REJECTED", s.plus(Duration.ofHours(2)));
        data.order(league, c, mc, 2, "BUY", 1, 10000, "FILLED", s.plus(Duration.ofDays(5))); // 가입 5일 뒤 첫 체결도 퍼널에 잡힌다
        data.member(league, d, "MEMBER", s.plus(Duration.ofDays(8)));
        long game = data.game(M.plusDays(3), kst(M.plusDays(3), 18, 30), kst(M.plusDays(3), 21, 30), "FINAL");
        data.settlement(game, M.plusDays(3), kst(M.plusDays(3), 22, 0));
        for (int day : new int[]{7, 14, 21, 28}) {
            data.daily(a, M.plusDays(day), true, true);
        }
        data.daily(b, M.plusDays(7), true, true);
        data.daily(b, M.plusDays(14), true, true);
        data.daily(c, M.plusDays(8), false, true);
        data.daily(d, M.plusDays(30), true, true);
        if (withNoise) {
            addNoise(s, league, M.plusDays(7));
        }
    }

    /**
     * 지표에서 빠져야 하는 사람들: 내부 계정, 사용 통계 OFF, 동의 행 없음, 탈퇴. 같은 날 가입해 같은 날 활동한다.
     * 활동일은 dataStart(가장 이른 요약 날짜)를 바꾸지 않도록 기존 데이터와 같은 날로 둔다.
     */
    private void addNoise(Instant signupAt, long league, LocalDate activeDay) {
        long internal = data.user(signupAt, "ON", signupAt, true);
        long off = data.user(signupAt, "OFF");
        long none = data.user(signupAt, null);
        long withdrawn = data.user(signupAt, "ON");
        data.withdraw(withdrawn, signupAt.plus(Duration.ofDays(20)));
        for (long u : new long[]{internal, off, none, withdrawn}) {
            long m = data.member(league, u, "MEMBER", signupAt.plus(Duration.ofHours(1)));
            data.order(league, u, m, 3, "BUY", 1, 10000, "FILLED", signupAt.plus(Duration.ofHours(2)));
            data.daily(u, activeDay, "{\"team_view\":3}", true, true);
            data.daily(u, Y, "{\"team_view\":1}", true, true);
            data.event(u, EventSource.SERVER, "team_view", "{\"team_code\":\"LG\"}", kst(Y.minusDays(1), 22, 0));
        }
    }

    @Test
    @DisplayName("가입 후 7일 퍼널: 다섯 명을 손으로 센 값과 같고, 가장 많이 빠지는 단계는 정산 때 보유다")
    void funnelMatchesHandCount() {
        fiveUserCohort(false);

        AdminAnalyticsView view = service.compute(MetricRange.TWELVE_WEEKS, NOW);

        assertThat(view.cohortFrom()).isEqualTo(LocalDate.of(2031, 3, 10));
        assertThat(view.cohortTo()).isEqualTo(Y);
        assertThat(view.funnel().eligible()).isEqualTo(5);
        assertThat(view.funnel().steps())
                .extracting(FunnelStep::step, FunnelStep::count, FunnelStep::denominator, FunnelStep::pct, FunnelStep::display)
                .containsExactly(
                        tuple("SIGNUP", 5L, 5L, 100.0, "5/5명"),
                        tuple("LEAGUE", 3L, 5L, 60.0, "3/5명"),
                        tuple("FIRST_FILL", 3L, 5L, 60.0, "3/5명"),
                        tuple("SECOND_FILL", 2L, 5L, 40.0, "2/5명"),
                        tuple("HELD_AT_SETTLEMENT", 1L, 5L, 20.0, "1/5명"));
        // 앞 단계 대비: 60/100=0.6, 60/60=1.0, 40/60=0.67, 20/40=0.5
        assertThat(view.funnel().lowestStep()).isEqualTo("HELD_AT_SETTLEMENT");
    }

    @Test
    @DisplayName("주차별 유지율: 1주 4명, 2주 2명, 3주 1명, 4주 2명")
    void retentionMatchesHandCount() {
        fiveUserCohort(false);

        AdminAnalyticsView view = service.compute(MetricRange.TWELVE_WEEKS, NOW);

        assertThat(view.retention().hiddenCount()).isZero();
        assertThat(view.retention().rows()).singleElement().satisfies(row -> {
            assertThat(row.cohort()).isEqualTo("2031-W17");
            assertThat(row.label()).isEqualTo("4월 21일 주");
            assertThat(row.size()).isEqualTo(5);
            assertThat(row.cells())
                    .extracting(RetentionCell::week, RetentionCell::active, RetentionCell::pct, RetentionCell::display,
                            RetentionCell::level)
                    .containsExactly(
                            tuple(1, 4L, 80.0, "4/5명", "HIGH"),
                            tuple(2, 2L, 40.0, "2/5명", "LOW"),
                            tuple(3, 1L, 20.0, "1/5명", "LOW"),
                            tuple(4, 2L, 40.0, "2/5명", "LOW"));
        });
        // MAU: 어제 - 27일(= M+14)부터 A·B·D. 한 주 전 창(M+7 ~ M+34)은 네 명
        assertThat(view.summary().mau().value()).isEqualTo(3);
        assertThat(view.summary().mau().previous()).isEqualTo(4);
        assertThat(view.summary().mau().trend()).isEqualTo("SIMILAR");
        assertThat(view.summary().dau().value()).isZero();
    }

    @Test
    @DisplayName("내부 계정·OFF·동의 행 없음·탈퇴자를 더해도 화면 숫자가 하나도 바뀌지 않는다")
    void excludedUsersDoNotChangeNumbers() {
        fiveUserCohort(false);
        d7Cohort(false);
        AdminAnalyticsView before = service.compute(MetricRange.TWELVE_WEEKS, NOW);

        data.resetAll();
        data.summaryFinishedAt(kst(TODAY, 4, 40));
        fiveUserCohort(true);
        d7Cohort(true);
        AdminAnalyticsView after = service.compute(MetricRange.TWELVE_WEEKS, NOW);

        assertThat(after).isEqualTo(before);
    }

    /**
     * 2031-05-22(어제 - 10일) 가입 다섯 명. 7일째 = 어제 - 3일.
     * P: 어제-3·어제 활동, Q: 어제-3, R: 어제-4(7일째 아님), S: 어제-3 리그 참여, T: 없음.
     */
    private long[] d7Cohort(boolean withNoise) {
        LocalDate signup = Y.minusDays(10);
        Instant s = kst(signup, 9, 0);
        long p = data.user(s, "ON");
        long q = data.user(s.plusSeconds(60), "ON");
        long r = data.user(s.plusSeconds(120), "ON");
        long sUser = data.user(s.plusSeconds(180), "ON");
        long t = data.user(s.plusSeconds(240), "ON");
        long league = data.league(p, s);
        data.daily(p, Y.minusDays(3), "{\"team_view\":1}", true, true);
        data.daily(p, Y, "{\"team_view\":2,\"page_view:home\":1}", true, true);
        data.daily(q, Y.minusDays(3), "{\"team_view\":1}", true, true);
        data.daily(r, Y.minusDays(4), "{\"ranking_view\":1}", true, true);
        data.member(league, sUser, "MEMBER", kst(Y.minusDays(3), 12, 0));
        if (withNoise) {
            addNoise(s, league, Y.minusDays(3));
        }
        return new long[]{p, q, r, sUser, t};
    }

    @Test
    @DisplayName("D7 유지율: 7일째에 활동한 3/5명, 한 주 전 창에 가입자가 없으면 비교하지 않는다")
    void d7MatchesHandCount() {
        d7Cohort(false);

        AdminAnalyticsView view = service.compute(MetricRange.FOUR_WEEKS, NOW);

        AdminAnalyticsView.Rate d7 = view.summary().d7();
        assertThat(d7.numerator()).isEqualTo(3);
        assertThat(d7.denominator()).isEqualTo(5);
        assertThat(d7.pct()).isEqualTo(60.0);
        assertThat(d7.display()).isEqualTo("3/5명");
        assertThat(d7.previous()).isNull();
        assertThat(d7.trend()).isNull();
        // DAU: 어제 P 한 명. 가장 이른 요약 날짜가 어제-4 라 한 주 전 값이 없다
        assertThat(view.summary().dau().value()).isEqualTo(1);
        assertThat(view.summary().dau().previous()).isNull();
        assertThat(view.summary().wau().value()).isEqualTo(4);
        assertThat(view.summary().wau().previous()).isNull();
        // 7일이 안 지났으므로 리텐션 칸은 모두 '—'
        assertThat(view.retention().rows()).singleElement()
                .satisfies(row -> assertThat(row.cells()).extracting(RetentionCell::display).containsOnly("—"));
    }

    @Test
    @DisplayName("기능 사용률: 분모는 WAU(4명), 고정 기능은 0명이어도 나오고 쓰인 화면만 page_view:화면 으로 더한다")
    void featureUsage() {
        d7Cohort(false);

        List<FeatureUsage> features = service.compute(MetricRange.FOUR_WEEKS, NOW).featureUsage();

        assertThat(features).hasSize(11);
        assertThat(features.subList(0, 3))
                .extracting(FeatureUsage::feature, FeatureUsage::users, FeatureUsage::pct, FeatureUsage::diff)
                .containsExactly(
                        tuple("team_view", 2L, 50.0, "비슷"),
                        tuple("page_view:home", 1L, 25.0, "비슷"),
                        tuple("ranking_view", 1L, 25.0, "비슷"));
        assertThat(features.subList(3, 11)).extracting(FeatureUsage::users).containsOnly(0L);
    }

    @Test
    @DisplayName("5명 미만 주는 월로 합치고, 합쳐도 5명 미만이면 숨긴 인원으로만 센다")
    void smallCohortsMergeIntoMonth() {
        for (int i = 0; i < 5; i++) {
            data.user(kst(LocalDate.of(2031, 3, 10), 9, i), "ON");
        }
        for (int i = 0; i < 3; i++) {
            data.user(kst(LocalDate.of(2031, 4, 8), 9, i), "ON");
        }
        for (int i = 0; i < 2; i++) {
            data.user(kst(LocalDate.of(2031, 4, 16), 9, i), "ON");
        }
        for (int i = 0; i < 2; i++) {
            data.user(kst(LocalDate.of(2031, 5, 6), 9, i), "ON");
        }

        AdminAnalyticsView view = service.compute(MetricRange.TWELVE_WEEKS, NOW);

        assertThat(view.retention().rows())
                .extracting(RetentionRow::cohort, RetentionRow::label, RetentionRow::size)
                .containsExactly(
                        tuple("2031-W11", "3월 10일 주", 5L),
                        tuple("2031-04", "4월(5명 미만 주 합침)", 5L));
        assertThat(view.retention().hiddenCount()).isEqualTo(2);
        assertThat(view.retention().rows().get(1).cells())
                .extracting(RetentionCell::display, RetentionCell::level)
                .containsOnly(tuple("0/5명", "LOW"));
    }

    @Test
    @DisplayName("가입 전 이탈: 코호트 날짜 범위의 개수만 더하고, 동의 화면 이탈 = 인증 성공 - 가입 완료")
    void signupDropoff() {
        LocalDate inside = LocalDate.of(2031, 5, 10);
        LocalDate outside = LocalDate.of(2031, 5, 4); // 4주 범위는 2031-05-05 부터
        increment(inside, SignupFunnelStep.SIGNUP_START, SignupFunnelDailyRepository.NO_REASON, 10);
        increment(inside, SignupFunnelStep.SIGNUP_FAIL, "kakao_cancel", 2);
        increment(inside, SignupFunnelStep.SIGNUP_FAIL, "other", 1);
        increment(inside, SignupFunnelStep.KAKAO_AUTH_OK, SignupFunnelDailyRepository.NO_REASON, 7);
        increment(inside, SignupFunnelStep.SIGNUP_DONE, SignupFunnelDailyRepository.NO_REASON, 5);
        increment(outside, SignupFunnelStep.SIGNUP_START, SignupFunnelDailyRepository.NO_REASON, 99);

        AdminAnalyticsView.SignupDropoff dropoff = service.compute(MetricRange.FOUR_WEEKS, NOW).signupDropoff();

        assertThat(dropoff).isEqualTo(new AdminAnalyticsView.SignupDropoff(10, 2, 2, 1, 5));
    }

    private void increment(LocalDate day, SignupFunnelStep step, String reason, int times) {
        for (int i = 0; i < times; i++) {
            funnelRepository.increment(day, step, reason);
        }
    }

    @Test
    @DisplayName("수집 상태: 버린 것이 받은 것의 1% 이상이면 경고, 05:00 까지 요약이 안 끝나도 경고")
    void ingestWarning() {
        data.summaryFinishedAt(kst(Y, 4, 40)); // 오늘은 아직 안 끝남
        ingestRepository.add(Y, EventSource.CLIENT, 200, 10, 1, Map.of(RejectReason.INVALID_PROPS, 1L));

        AdminAnalyticsView.Ingest early = service.compute(MetricRange.FOUR_WEEKS, kst(TODAY, 4, 0)).ingest();
        assertThat(early.clientEvents()).isEqualTo(200);
        assertThat(early.serverEvents()).isZero();
        assertThat(early.rejected()).containsExactlyEntriesOf(Map.of("INVALID_PROPS", 1L));
        assertThat(early.lateRatio()).isEqualTo(5.0);
        assertThat(early.warning()).isFalse();

        assertThat(service.compute(MetricRange.FOUR_WEEKS, kst(TODAY, 5, 30)).warning()).isTrue();
        data.summaryFinishedAt(kst(TODAY, 4, 40));
        assertThat(service.compute(MetricRange.FOUR_WEEKS, kst(TODAY, 5, 30)).warning()).isFalse();

        ingestRepository.add(Y, EventSource.SERVER, 0, 0, 2, Map.of()); // 받은 200건 중 3건을 버림 → 1% 이상
        assertThat(service.compute(MetricRange.FOUR_WEEKS, kst(TODAY, 5, 30)).ingest().warning()).isTrue();
    }

    @Test
    @DisplayName("경기일: 경기 종료 뒤 2시간 안에 활동한 사람 비율, 경기 없는 날은 빠진다")
    void gameDay() {
        LocalDate gameDate = Y.minusDays(1);
        long p = data.user(kst(Y.minusDays(20), 9, 0), "ON");
        long q = data.user(kst(Y.minusDays(20), 9, 1), "ON");
        data.daily(p, gameDate, true, true);
        data.daily(q, gameDate, true, true);
        data.daily(q, Y, true, true);
        data.game(gameDate, kst(gameDate, 18, 30), kst(gameDate, 21, 30), "FINAL");
        data.event(p, EventSource.SERVER, "team_view", "{\"team_code\":\"LG\"}", kst(gameDate, 22, 0));
        data.event(q, EventSource.SERVER, "team_view", "{\"team_code\":\"LG\"}", kst(gameDate, 8, 0));

        AdminAnalyticsView.GameDay gameDay = service.compute(MetricRange.FOUR_WEEKS, NOW).gameDay();

        assertThat(gameDay.days()).hasSize(14);
        assertThat(gameDay.days()).filteredOn(GameDayPoint::hasGame)
                .extracting(GameDayPoint::date, GameDayPoint::dau)
                .containsExactly(tuple(gameDate, 2L));
        assertThat(gameDay.afterGameRatio()).isEqualTo(50.0);
    }

    @Test
    @DisplayName("같은 범위는 5분 동안 캐시한 값을 돌려준다")
    void cachesPerRange() {
        AdminAnalyticsView first = service.view(MetricRange.FOUR_WEEKS);
        assertThat(service.view(MetricRange.FOUR_WEEKS)).isSameAs(first);
        assertThat(service.view(MetricRange.TWELVE_WEEKS)).isNotSameAs(first);
        service.clearCache();
        assertThat(service.view(MetricRange.FOUR_WEEKS)).isNotSameAs(first);
    }
}
