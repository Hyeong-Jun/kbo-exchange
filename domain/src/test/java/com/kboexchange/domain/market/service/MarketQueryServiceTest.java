package com.kboexchange.domain.market.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import com.kboexchange.domain.league.service.LeagueService;
import com.kboexchange.domain.market.GameFixture;
import com.kboexchange.domain.market.domain.GameResult;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.HaltReason;
import com.kboexchange.domain.market.dto.TeamDetailView;
import com.kboexchange.domain.market.dto.TeamRowView;
import com.kboexchange.domain.market.dto.TeamsView;
import com.kboexchange.domain.order.domain.OrderSide;
import com.kboexchange.domain.order.dto.PlaceOrderCommand;
import com.kboexchange.domain.order.service.OrderService;
import com.kboexchange.domain.settlement.domain.SettlementSource;
import com.kboexchange.domain.settlement.service.GameSettlementService;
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
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 시세 목록과 구단 상세 조회(docs/api/market.md). 저장된 값만 읽는지, 보유·현금이 맞게 붙는지 본다. */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class MarketQueryServiceTest {

    private static final long LG = 1;
    private static final long OB = 2;
    private static final long HH = 8;

    @Autowired
    private MarketQueryService queryService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private GameSettlementService settlementService;
    @Autowired
    private LeagueService leagueService;
    @Autowired
    private MarketProperties properties;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;

    private GameFixture fixture;
    private User user;
    private Long leagueId;

    @BeforeEach
    void setUp() {
        fixture = new GameFixture(jdbc);
        user = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        leagueId = leagueService.create(user.getId(), "조회 테스트 리그").leagueId();
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
        jdbc.sql("DELETE FROM tb_leagues WHERE id = :id").param("id", leagueId).update();
        jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", user.getId()).update();
    }

    private TeamRowView row(TeamsView view, long teamId) {
        return view.teams().stream().filter(t -> t.teamId().equals(teamId)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("시세 목록은 10개 구단을 기본 순서로 주고, 리그 없이는 myQty 가 null, 리그를 주면 0 또는 보유 수량이다")
    void teamsListsTenTeams() {
        orderService.place(new PlaceOrderCommand(user.getId(), leagueId, HH, OrderSide.BUY, 3,
                UUID.randomUUID().toString(), null));

        TeamsView withoutLeague = queryService.teams(user.getId(), Optional.empty());
        assertThat(withoutLeague.serverTime()).isNotNull();
        assertThat(withoutLeague.teams()).hasSize(10);
        assertThat(withoutLeague.teams().get(0).code()).isEqualTo("LG");
        assertThat(withoutLeague.teams().get(9).code()).isEqualTo("WO");
        assertThat(withoutLeague.teams()).allSatisfy(t -> {
            assertThat(t.price()).isEqualTo(10_000L);
            assertThat(t.myQty()).isNull();
            assertThat(t.tradingHalted()).isFalse();
        });

        TeamsView withLeague = queryService.teams(user.getId(), Optional.of(leagueId));
        assertThat(row(withLeague, HH).myQty()).isEqualTo(3);
        assertThat(row(withLeague, LG).myQty()).isZero();
    }

    @Test
    @DisplayName("멤버가 아닌 리그로 목록·상세를 보면 거절한다")
    void rejectsNonMember() {
        User stranger = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        try {
            assertThatThrownBy(() -> queryService.teams(stranger.getId(), Optional.of(leagueId)))
                    .isInstanceOf(NotLeagueMemberException.class);
            assertThatThrownBy(() -> queryService.teamDetail(stranger.getId(), LG, leagueId))
                    .isInstanceOf(NotLeagueMemberException.class);
        } finally {
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", stranger.getId()).update();
        }
    }

    @Test
    @DisplayName("구단 상세: 개막가로 시작하는 추이, 0주면 holding null, 사면 수량·평가·수익률, 현금")
    void teamDetailShowsHoldingAndSeries() {
        TeamDetailView before = queryService.teamDetail(user.getId(), LG, leagueId);
        assertThat(before.team().teamId()).isEqualTo(LG);
        assertThat(before.team().myQty()).isZero();
        assertThat(before.holding()).isNull();
        assertThat(before.cash()).isEqualTo(1_000_000L);
        assertThat(before.series()).isNotEmpty();
        assertThat(before.series().get(0).price()).isEqualTo(10_000L);
        assertThat(before.recentGames()).hasSize(properties.recentGameDays());
        assertThat(before.recentGames()).allSatisfy(g -> assertThat(g.dividendPerShare()).isNull());

        orderService.place(new PlaceOrderCommand(user.getId(), leagueId, LG, OrderSide.BUY, 4,
                UUID.randomUUID().toString(), null));

        TeamDetailView after = queryService.teamDetail(user.getId(), LG, leagueId);
        assertThat(after.holding()).isNotNull();
        assertThat(after.holding().qty()).isEqualTo(4);
        assertThat(after.holding().avgBuyPrice()).isEqualTo(10_000L);
        assertThat(after.holding().valuation()).isEqualTo(40_000L);
        assertThat(after.holding().returnPct()).isEqualByComparingTo("0.00");
        assertThat(after.cash()).isEqualTo(960_000L);
        assertThat(after.team().myQty()).isEqualTo(4);
    }

    @Test
    @DisplayName("정산된 경기가 있으면 등락·마지막 경기·최근 경기에 저장된 값이 그대로 나온다")
    void detailReflectsSettledGame() {
        Instant now = clock.instant();
        LocalDate yesterday = KoreaTime.dateOf(now).minusDays(1);
        Instant startedYesterday = now.minus(Duration.ofDays(1));
        long gameId = fixture.game(yesterday, startedYesterday, OB, LG, 0, GameStatus.FINAL, 5, 3,
                startedYesterday.plus(Duration.ofHours(3)), startedYesterday.plus(Duration.ofHours(3)));
        fixture.price(OB, yesterday, gameId, 10_260L, new BigDecimal("2.60"));
        fixture.price(LG, yesterday, gameId, 9_740L, new BigDecimal("-2.60"));

        TeamsView list = queryService.teams(user.getId(), Optional.empty());
        assertThat(list.priceAsOf()).isEqualTo(yesterday);
        assertThat(row(list, OB).price()).isEqualTo(10_260L);
        assertThat(row(list, OB).changePct()).isEqualByComparingTo("2.60");
        assertThat(row(list, OB).changeAmount()).isEqualTo(260L);
        assertThat(row(list, LG).changeAmount()).isEqualTo(-260L);
        assertThat(row(list, OB).haltReason()).isNull();

        TeamDetailView detail = queryService.teamDetail(user.getId(), LG, leagueId);
        assertThat(detail.lastGame()).isNotNull();
        assertThat(detail.lastGame().gameDate()).isEqualTo(yesterday);
        assertThat(detail.lastGame().opponentShortName()).isEqualTo("두산");
        assertThat(detail.lastGame().result()).isEqualTo(GameResult.LOSS);
        assertThat(detail.lastGame().score()).isEqualTo("3:5");
        assertThat(detail.lastGame().changePct()).isEqualByComparingTo("-2.60");
        assertThat(detail.series()).hasSize(2);
        assertThat(detail.series().get(1).price()).isEqualTo(9_740L);

        TeamDetailView.RecentGame first = detail.recentGames().get(0);
        assertThat(first.gameDate()).isEqualTo(yesterday);
        assertThat(first.gameId()).isEqualTo(gameId);
        assertThat(first.result()).isEqualTo(GameResult.LOSS);
        assertThat(first.changePct()).isEqualByComparingTo("-2.60");
        assertThat(detail.recentGames().get(1).gameId()).isNull();
    }

    @Test
    @DisplayName("최근 경기의 주당 배당: 정산된 경기에서 이겼으면 그 경기의 주당 배당, 졌으면 0, 미정산이면 null")
    void recentGamesDividendPerShare() {
        Instant now = clock.instant();
        LocalDate yesterday = KoreaTime.dateOf(now).minusDays(1);
        LocalDate twoDaysAgo = yesterday.minusDays(1);
        Instant startedYesterday = now.minus(Duration.ofDays(1));
        long won = fixture.game(twoDaysAgo, startedYesterday.minus(Duration.ofDays(1)), LG, OB, 0, GameStatus.FINAL,
                7, 2, startedYesterday.minus(Duration.ofDays(1)).plus(Duration.ofHours(3)), null);
        settlementService.settle(won, SettlementSource.COLLECTOR, null, now);
        long unsettled = fixture.game(yesterday, startedYesterday, OB, LG, 0, GameStatus.FINAL, 4, 3,
                startedYesterday.plus(Duration.ofHours(3)), null);

        TeamDetailView lg = queryService.teamDetail(user.getId(), LG, leagueId);
        TeamDetailView.RecentGame lgYesterday = lg.recentGames().get(0);
        assertThat(lgYesterday.gameId()).isEqualTo(unsettled);
        assertThat(lgYesterday.dividendPerShare()).isNull();
        TeamDetailView.RecentGame lgWon = lg.recentGames().get(1);
        assertThat(lgWon.gameId()).isEqualTo(won);
        assertThat(lgWon.result()).isEqualTo(GameResult.WIN);
        assertThat(lgWon.dividendPerShare()).isEqualTo(20L); // 경기 전 10,000P × 0.2%(V8)
        assertThat(lgWon.changePct()).isEqualByComparingTo("3.20"); // 5점 차

        TeamDetailView.RecentGame obLost = queryService.teamDetail(user.getId(), OB, leagueId).recentGames().get(1);
        assertThat(obLost.gameId()).isEqualTo(won);
        assertThat(obLost.dividendPerShare()).isZero();
    }

    @Test
    @DisplayName("오늘 경기는 todayGame 에 상대·홈/원정·시작 시각이 담기고, 시작됐으면 tradingHalted 다")
    void todayGameAndHalt() {
        Instant now = clock.instant();
        fixture.todayGame(now, now.minus(Duration.ofMinutes(5)), HH, OB, GameStatus.IN_PROGRESS);

        TeamsView list = queryService.teams(user.getId(), Optional.empty());
        TeamRowView hh = row(list, HH);
        assertThat(hh.todayGame()).isNotNull();
        assertThat(hh.todayGame().isHome()).isTrue();
        assertThat(hh.todayGame().opponentShortName()).isEqualTo("두산");
        assertThat(hh.todayGame().status()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(hh.tradingHalted()).isTrue();
        assertThat(hh.haltReason()).isEqualTo(HaltReason.IN_GAME);
        assertThat(row(list, OB).todayGame().isHome()).isFalse();
        assertThat(row(list, LG).todayGame()).isNull();
    }
}
