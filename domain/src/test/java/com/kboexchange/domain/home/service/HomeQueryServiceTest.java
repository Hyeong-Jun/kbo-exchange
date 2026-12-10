package com.kboexchange.domain.home.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.home.domain.SeasonState;
import com.kboexchange.domain.home.domain.TodayGamesState;
import com.kboexchange.domain.home.dto.HomeView;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import com.kboexchange.domain.league.domain.RankBasis;
import com.kboexchange.domain.league.dto.LeagueCreated;
import com.kboexchange.domain.league.dto.LeagueRanking;
import com.kboexchange.domain.league.service.LeagueService;
import com.kboexchange.domain.league.service.RankingService;
import com.kboexchange.domain.market.GameFixture;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.order.domain.OrderSide;
import com.kboexchange.domain.order.dto.PlaceOrderCommand;
import com.kboexchange.domain.order.service.OrderService;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 홈 화면 규칙(docs/screens.md HOME-01, docs/api/home.md '홈 응답')을 실제 DDL 위에서 확인한다.
 * 기준가는 V4 seed 개막가 10,000P. 경기와 기준가 변동은 테이블에 직접 넣는다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class HomeQueryServiceTest {

    private static final long LG = 1;
    private static final long OB = 2;
    private static final long SSG = 3;
    private static final long KT = 4;

    @Autowired
    private HomeQueryService homeQueryService;
    @Autowired
    private RankingService rankingService;
    @Autowired
    private LeagueService leagueService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;

    private GameFixture fixture;
    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> leagueIds = new ArrayList<>();
    private User me;
    private Long leagueId;

    @BeforeEach
    void setUp() {
        fixture = new GameFixture(jdbc);
        me = newUser();
        LeagueCreated created = leagueService.create(me.getId(), "홈 테스트");
        leagueIds.add(created.leagueId());
        leagueId = created.leagueId();
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
        for (Long id : leagueIds) {
            jdbc.sql("DELETE FROM tb_leagues WHERE id = :id").param("id", id).update();
        }
        for (Long id : userIds) {
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", id).update();
        }
        leagueIds.clear();
        userIds.clear();
    }

    private User newUser() {
        User user = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        userIds.add(user.getId());
        return user;
    }

    private void buy(long teamId, int qty) {
        orderService.place(new PlaceOrderCommand(me.getId(), leagueId, teamId, OrderSide.BUY, qty,
                UUID.randomUUID().toString(), null));
    }

    private HomeView home() {
        return homeQueryService.home(me.getId(), leagueId);
    }

    // ---- 총자산·보유 ----

    @Test
    @DisplayName("보유가 없으면 총자산은 현금이고 수익률 0.00%, 순위 1위(LIVE), 어제 정산은 null")
    void emptyPortfolio() {
        HomeView view = home();

        assertThat(view.league().leagueId()).isEqualTo(leagueId);
        assertThat(view.league().memberCount()).isEqualTo(1);
        HomeView.Assets a = view.assets();
        assertThat(a.cash()).isEqualTo(1_000_000L);
        assertThat(a.holdingsValue()).isZero();
        assertThat(a.totalAssets()).isEqualTo(1_000_000L);
        assertThat(a.initialCash()).isEqualTo(1_000_000L);
        assertThat(a.returnPct()).isEqualByComparingTo("0.00");
        assertThat(a.rank()).isEqualTo(1);
        assertThat(a.rankBasis()).isEqualTo(RankBasis.LIVE);
        assertThat(a.rankAsOf()).isNull();
        assertThat(view.holdings()).isEmpty();
        assertThat(view.lastSettlement()).isNull();
        assertThat(view.daysToOpening()).isNull();
    }

    @Test
    @DisplayName("보유는 평가액 큰 순서이고 등락은 직전 기준가 대비이며 총자산에 반영된다")
    void holdingsSortedByValuation() {
        buy(LG, 10);   // 100,000
        buy(SSG, 30);  // 300,000 → 현금 600,000
        fixture.price(LG, KoreaTime.dateOf(clock.instant()), null, 10_200, BigDecimal.valueOf(2.00));

        HomeView view = home();

        assertThat(view.holdings()).extracting(HomeView.HoldingRow::teamId).containsExactly(SSG, LG);
        HomeView.HoldingRow lg = view.holdings().get(1);
        assertThat(lg.shortName()).isEqualTo("LG");
        assertThat(lg.qty()).isEqualTo(10);
        assertThat(lg.price()).isEqualTo(10_200);
        assertThat(lg.valuation()).isEqualTo(102_000);
        assertThat(lg.changePct()).isEqualByComparingTo("2.00");
        assertThat(lg.changeAmount()).isEqualTo(200);
        assertThat(view.holdings().get(0).changeAmount()).isZero();

        HomeView.Assets a = view.assets();
        assertThat(a.cash()).isEqualTo(600_000L);
        assertThat(a.holdingsValue()).isEqualTo(402_000L);
        assertThat(a.totalAssets()).isEqualTo(1_002_000L);
        assertThat(a.returnPct()).isEqualByComparingTo("0.20");
    }

    @Test
    @DisplayName("홈 카드의 순위는 리그 순위 화면의 내 순위와 같다(LEG-01 완료 기준)")
    void rankMatchesRankingScreen() {
        User friend = newUser();
        String code = jdbc.sql("SELECT code FROM tb_league_invites WHERE league_id = :id ORDER BY id LIMIT 1")
                .param("id", leagueId).query(String.class).single();
        leagueService.join(friend.getId(), code);
        orderService.place(new PlaceOrderCommand(friend.getId(), leagueId, LG, OrderSide.BUY, 50,
                UUID.randomUUID().toString(), null));
        fixture.price(LG, KoreaTime.dateOf(clock.instant()), null, 10_200, BigDecimal.valueOf(2.00));

        HomeView view = home();
        LeagueRanking.Row myRow = rankingService.ranking(me.getId(), leagueId).ranking().rowOf(me.getId()).orElseThrow();

        assertThat(view.assets().rank()).isEqualTo(2);
        assertThat(view.assets().rank()).isEqualTo(myRow.rank());
        assertThat(view.league().memberCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("멤버가 아닌 리그는 거절한다")
    void rejectsNonMember() {
        User stranger = newUser();
        assertThatThrownBy(() -> homeQueryService.home(stranger.getId(), leagueId))
                .isInstanceOf(NotLeagueMemberException.class);
    }

    // ---- 오늘 경기 ----

    @Test
    @DisplayName("오늘 경기가 없으면 NO_GAME 이고 firstStartsAt 은 null, 올해 경기가 없으면 PRE_SEASON")
    void noGameToday() {
        HomeView view = home();

        assertThat(view.todayGames().kstDate()).isEqualTo(KoreaTime.dateOf(clock.instant()));
        assertThat(view.todayGames().state()).isEqualTo(TodayGamesState.NO_GAME);
        assertThat(view.todayGames().firstStartsAt()).isNull();
        assertThat(view.todayGames().games()).isEmpty();
        assertThat(view.seasonState()).isEqualTo(SeasonState.PRE_SEASON);
    }

    @Test
    @DisplayName("모두 시작 전이면 BEFORE_FIRST 와 가장 이른 시작 시각, 내가 가진 구단은 iHold 로 표시되고 시즌 중이 된다")
    void beforeFirstGame() {
        Instant now = clock.instant();
        Instant later = now.plus(Duration.ofHours(2));
        Instant soon = now.plus(Duration.ofHours(1));
        fixture.todayGame(now, later, LG, OB, GameStatus.SCHEDULED);
        fixture.todayGame(now, soon, SSG, KT, GameStatus.SCHEDULED);
        buy(KT, 5);

        HomeView.TodayGames t = home().todayGames();

        assertThat(t.state()).isEqualTo(TodayGamesState.BEFORE_FIRST);
        assertThat(t.firstStartsAt()).isEqualTo(soon.truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        assertThat(t.games()).hasSize(2);
        HomeView.Game first = t.games().get(0); // 시작 시각 순
        assertThat(first.homeShortName()).isEqualTo("SSG");
        assertThat(first.awayShortName()).isEqualTo("KT");
        assertThat(first.iHoldHome()).isFalse();
        assertThat(first.iHoldAway()).isTrue();
        assertThat(first.status()).isEqualTo(GameStatus.SCHEDULED);
        assertThat(home().seasonState()).isEqualTo(SeasonState.IN_SEASON);
    }

    @Test
    @DisplayName("하나라도 시작했고 끝나지 않은 경기가 있으면 IN_PROGRESS(상태가 SCHEDULED 라도 시각이 지났으면 시작으로 본다)")
    void inProgress() {
        Instant now = clock.instant();
        fixture.todayGame(now, now.minus(Duration.ofMinutes(10)), LG, OB, GameStatus.SCHEDULED);
        fixture.todayGame(now, now.plus(Duration.ofHours(3)), SSG, KT, GameStatus.SCHEDULED);

        assertThat(home().todayGames().state()).isEqualTo(TodayGamesState.IN_PROGRESS);
    }

    @Test
    @DisplayName("시작한 경기가 모두 끝났고 정산 전이면 SETTLING, 모두 정산되면 DONE, 취소만 있으면 NO_GAME")
    void settlingDoneAndCanceled() {
        Instant now = clock.instant();
        LocalDate today = KoreaTime.dateOf(now);
        Instant started = now.minus(Duration.ofHours(3));
        long finalGame = fixture.game(today, started, LG, OB, 0, GameStatus.FINAL, 5, 3, now.minus(Duration.ofMinutes(5)), null);
        assertThat(home().todayGames().state()).isEqualTo(TodayGamesState.SETTLING);

        jdbc.sql("UPDATE tb_games SET settled_at = :at WHERE id = :id")
                .param("at", java.time.LocalDateTime.ofInstant(now, java.time.ZoneOffset.UTC))
                .param("id", finalGame).update();
        assertThat(home().todayGames().state()).isEqualTo(TodayGamesState.DONE);

        fixture.cleanUp();
        fixture.game(today, started, SSG, KT, 0, GameStatus.CANCELED, null, null, null, null);
        HomeView.TodayGames t = home().todayGames();
        assertThat(t.state()).isEqualTo(TodayGamesState.NO_GAME);
        assertThat(t.games()).hasSize(1); // 취소 경기도 목록에는 보인다('취소' 표시)
        assertThat(t.games().get(0).status()).isEqualTo(GameStatus.CANCELED);
        assertThat(t.firstStartsAt()).isNull();
    }
}
