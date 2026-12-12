package com.kboexchange.analytics.activity.service;

import com.kboexchange.analytics.activity.dto.MyActivityView;
import com.kboexchange.analytics.activity.dto.MyActivityView.BoughtTeam;
import com.kboexchange.analytics.support.FlywayCleanMigrateConfig;
import com.kboexchange.analytics.support.TestData;
import com.kboexchange.domain.league.domain.LeagueNotFoundException;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static com.kboexchange.analytics.support.TestData.kst;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** 내 활동(USR-04, GET /api/me/activity). 시즌 2031, 구단 1=LG, 2=두산(OB). */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class MyActivityServiceTest {

    private static final int SEASON = 2031;
    private static final LocalDate D1 = LocalDate.of(SEASON, 4, 1);

    @Autowired
    private MyActivityService service;
    @Autowired
    private TestData data;

    private long user;
    private long league;
    private long member;

    @BeforeEach
    void setUp() {
        data.resetAll();
        Instant joined = kst(D1.minusDays(10), 9, 0);
        user = data.user(joined, "ON");
        long other = data.user(joined, "ON");
        league = data.league(user, joined);
        member = data.member(league, user, "OWNER", joined);
        data.member(league, other, "MEMBER", joined);
    }

    /**
     * LG: 10주 @10,000 + 10주 @12,000(평단 11,000) → 5주 @13,000 매도(실현 +10,000) → 남은 15주, 마지막 기준가 12,500(평가 +22,500),
     * 배당 3,000 → 손익 35,500, 매수 금액 220,000 대비 16.1%. 두산: 1주 @9,000, 기준가 8,000(평가 -1,000), 배당 500.
     */
    private void trading() {
        data.order(league, user, member, 1, "BUY", 10, 10000, "FILLED", kst(D1, 10, 0));
        data.order(league, user, member, 1, "BUY", 10, 12000, "FILLED", kst(D1.plusDays(1), 10, 0));
        data.order(league, user, member, 2, "BUY", 1, 9000, "FILLED", kst(D1.plusDays(1), 11, 0));
        data.order(league, user, member, 1, "SELL", 5, 13000, "FILLED", kst(D1.plusDays(2), 10, 0));
        data.order(league, user, member, 3, "BUY", 1, 9000, "REJECTED", kst(D1.plusDays(2), 11, 0));
        data.price(1, SEASON, D1, 11000);
        data.price(1, SEASON, D1.plusDays(2), 12500);
        data.price(2, SEASON, D1, 8000);
        long game = data.game(D1.plusDays(1), kst(D1.plusDays(1), 18, 30), kst(D1.plusDays(1), 21, 30), "FINAL");
        long settlement = data.settlement(game, D1.plusDays(1), kst(D1.plusDays(1), 22, 0));
        data.memberDividend(settlement, league, member, user, 1, 20, 3000, kst(D1.plusDays(1), 22, 0));
        data.memberDividend(settlement, league, member, user, 2, 1, 500, kst(D1.plusDays(1), 22, 0));
        data.snapshot(league, user, member, D1, "1.50", 2);
        data.snapshot(league, user, member, D1.plusDays(1), "2.25", 1);
    }

    @Test
    @DisplayName("수익률·순위 추이, 거래, 배당, 많이 산 구단, 가장 많이 번 구단을 계산한다")
    void tradingSummary() {
        trading();
        data.summaryFinishedAt(kst(D1.plusDays(9), 4, 40));

        MyActivityView view = service.activity(user, league, SEASON);

        assertThat(view.season()).isEqualTo(SEASON);
        assertThat(view.asOf()).isEqualTo(D1.plusDays(8));
        assertThat(view.league().memberCount()).isEqualTo(2);
        assertThat(view.returnPct()).isEqualByComparingTo("2.25");
        assertThat(view.rank()).isEqualTo(1);
        assertThat(view.returnSeries()).hasSize(2);
        assertThat(view.trades()).isEqualTo(new MyActivityView.Trades(4, 3, 1));
        assertThat(view.dividends().total()).isEqualTo(3500);
        assertThat(view.dividends().topTeam().code()).isEqualTo("LG");
        assertThat(view.dividends().topTeam().amount()).isEqualTo(3000);
        assertThat(view.topBoughtTeams()).extracting(BoughtTeam::code, BoughtTeam::buyCount)
                .containsExactly(tuple("LG", 2L), tuple("OB", 1L));
        assertThat(view.bestTeam().code()).isEqualTo("LG");
        assertThat(view.bestTeam().profit()).isEqualTo(35500);
        assertThat(view.bestTeam().returnPct()).isEqualByComparingTo(new BigDecimal("16.1"));
    }

    @Test
    @DisplayName("동의 ON 이면 서버 활동일·최장 연속일·가장 많이 본 구단(같으면 나중에 본 쪽)을 준다")
    void consentOnFields() {
        data.daily(user, D1, true, true);
        data.daily(user, D1.plusDays(1), true, true);
        data.daily(user, D1.plusDays(3), true, true);
        data.daily(user, D1.plusDays(4), false, true); // 브라우저 이벤트만 있는 날은 서버 활동일이 아니다
        data.teamDaily(user, D1, "LG", 3, kst(D1, 10, 0));
        data.teamDaily(user, D1.plusDays(1), "OB", 3, kst(D1.plusDays(1), 10, 0));

        MyActivityView view = service.activity(user, league, SEASON);

        assertThat(view.activeDays()).isEqualTo(3);
        assertThat(view.longestStreak()).isEqualTo(2);
        assertThat(view.topViewedTeam().code()).isEqualTo("OB");
        assertThat(view.topViewedTeam().views()).isEqualTo(3);
        assertThat(view.analyticsConsent()).isEqualTo("ON");
        // 거래가 없으면 비어 있다
        assertThat(view.bestTeam()).isNull();
        assertThat(view.trades()).isEqualTo(new MyActivityView.Trades(0, 0, 0));
        assertThat(view.returnPct()).isNull();
        assertThat(view.asOf()).isNull();
    }

    @Test
    @DisplayName("동의 OFF 면 분석 기록에서 읽는 값은 null 이고, 거래 기록에서 읽는 값은 그대로 준다")
    void consentOffFields() {
        trading();
        data.daily(user, D1, true, true);
        data.setConsent(user, "OFF", kst(D1.plusDays(5), 9, 0));

        MyActivityView view = service.activity(user, league, SEASON);

        assertThat(view.activeDays()).isNull();
        assertThat(view.longestStreak()).isNull();
        assertThat(view.topViewedTeam()).isNull();
        assertThat(view.analyticsConsent()).isEqualTo("OFF");
        assertThat(view.bestTeam()).isNotNull();
    }

    @Test
    @DisplayName("지난 시즌은 OFF_SEASON, 앞으로의 시즌은 PRE_SEASON")
    void seasonState() {
        assertThat(service.activity(user, league, 2020).seasonState()).isEqualTo("OFF_SEASON");
        assertThat(service.activity(user, league, 2099).seasonState()).isEqualTo("PRE_SEASON");
        assertThat(service.activity(user, league, 2020).trades().total()).isZero();
    }

    @Test
    @DisplayName("없는 리그, 멤버가 아닌 리그는 예외")
    void accessRules() {
        long stranger = data.user(Instant.now(), "ON");
        assertThatThrownBy(() -> service.activity(stranger, league, SEASON)).isInstanceOf(NotLeagueMemberException.class);
        assertThatThrownBy(() -> service.activity(user, league + 1000, SEASON)).isInstanceOf(LeagueNotFoundException.class);
    }

    @Test
    @DisplayName("최장 연속일")
    void longestStreak() {
        assertThat(MyActivityService.longestStreak(List.of())).isZero();
        assertThat(MyActivityService.longestStreak(List.of(D1, D1.plusDays(1), D1.plusDays(2), D1.plusDays(5)))).isEqualTo(3);
        assertThat(MyActivityService.longestStreak(List.of(D1, D1.plusDays(2)))).isEqualTo(1);
    }
}
