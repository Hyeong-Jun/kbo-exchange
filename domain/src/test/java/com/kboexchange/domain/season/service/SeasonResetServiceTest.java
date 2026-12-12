package com.kboexchange.domain.season.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.domain.League;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.RankBasis;
import com.kboexchange.domain.league.domain.RankSnapshot;
import com.kboexchange.domain.league.dto.LeagueCreated;
import com.kboexchange.domain.league.dto.LeagueRanking;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.league.repository.RankSnapshotRepository;
import com.kboexchange.domain.league.service.LeagueService;
import com.kboexchange.domain.league.service.RankingService;
import com.kboexchange.domain.market.GameFixture;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.dto.TeamDetailView;
import com.kboexchange.domain.market.dto.TeamRowView;
import com.kboexchange.domain.market.dto.TeamsView;
import com.kboexchange.domain.market.service.MarketQueryService;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 1월 1일 시즌 초기화(docs/api/settlement.md '1월 1일 시즌 초기화', '완료 기준')를 실제 DDL 위에서 확인한다.
 * 시계를 2027-01-01 01:00 KST 로 고정한다. 2026 시즌 행(V4 개막가, V6 tb_seasons)은 그대로 두고 2027 행만 만들고 지운다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class SeasonResetServiceTest {

    private static final long LG = 1;
    private static final Instant NEW_YEAR = ZonedDateTime.of(2027, 1, 1, 1, 0, 0, 0, KoreaTime.KST).toInstant();
    private static final LocalDate JAN_1 = LocalDate.of(2027, 1, 1);

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock newYearClock() {
            return Clock.fixed(NEW_YEAR, KoreaTime.KST);
        }
    }

    @Autowired
    private SeasonResetService resetService;
    @Autowired
    private RankingService rankingService;
    @Autowired
    private MarketQueryService marketQueryService;
    @Autowired
    private LeagueService leagueService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private LeagueRepository leagueRepository;
    @Autowired
    private LeagueMemberRepository memberRepository;
    @Autowired
    private RankSnapshotRepository snapshotRepository;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;

    private GameFixture fixture;
    private User user;
    private LeagueCreated league;

    @BeforeEach
    void setUp() {
        fixture = new GameFixture(jdbc);
        user = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        league = leagueService.create(user.getId(), "초기화 리그");
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
        jdbc.sql("DELETE FROM tb_team_prices WHERE season_year = 2027").update();
        jdbc.sql("DELETE FROM tb_seasons WHERE season_year = 2027").update();
        jdbc.sql("DELETE FROM tb_leagues WHERE id = :id").param("id", league.leagueId()).update();
        jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", user.getId()).update();
    }

    private LeagueMember member() {
        return memberRepository.findByLeagueIdAndUserId(league.leagueId(), user.getId()).orElseThrow();
    }

    @Test
    @DisplayName("두 번 돌려도 한 번만 바뀐다: 개막가 10개, 보유 삭제, 자금 1,000,000P, 지난 시즌 스냅샷은 남긴다")
    void resetsOnce() {
        orderService.place(new PlaceOrderCommand(user.getId(), league.leagueId(), LG, OrderSide.BUY, 10,
                UUID.randomUUID().toString(), null));
        LeagueMember before = member();
        snapshotRepository.save(new RankSnapshot(league.leagueId(), user.getId(), before.getId(),
                LocalDate.of(2026, 12, 31), 1_050_000, new BigDecimal("5.00"), 1, clock.instant()));

        Optional<SeasonResetService.Result> first = resetService.resetIfNeeded(clock.instant());
        Optional<SeasonResetService.Result> second = resetService.resetIfNeeded(clock.instant());

        assertThat(first).isPresent();
        assertThat(first.get().seasonYear()).isEqualTo(2027);
        assertThat(first.get().memberCount()).isPositive();
        assertThat(first.get().holdingsDeleted()).isPositive();
        assertThat(second).isEmpty();

        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_team_prices WHERE season_year = 2027 AND game_id IS NULL "
                + "AND price = 10000 AND price_date = '2027-01-01'").query(Long.class).single()).isEqualTo(10);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_holdings WHERE league_member_id = :m")
                .param("m", before.getId()).query(Long.class).single()).isZero();
        LeagueMember after = member();
        assertThat(after.getCash()).isEqualTo(1_000_000L);
        assertThat(after.getInitialCash()).isEqualTo(1_000_000L);
        assertThat(jdbc.sql("SELECT reset_member_count FROM tb_seasons WHERE season_year = 2027 AND reset_at IS NOT NULL")
                .query(Integer.class).single()).isEqualTo(first.get().memberCount());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_rank_snapshots WHERE league_id = :l AND kst_date = '2026-12-31'")
                .param("l", league.leagueId()).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("초기화 뒤 순위는 LIVE(지난 시즌 스냅샷을 쓰지 않음)이고, 시세 추이·등락·마지막 경기는 새 개막가부터")
    void readsStartFromNewSeason() {
        long lastSeasonGame = fixture.game(LocalDate.of(2026, 10, 1), NEW_YEAR.minusSeconds(90L * 24 * 3600), LG, 2, 0,
                GameStatus.FINAL, 6, 1, NEW_YEAR.minusSeconds(89L * 24 * 3600), NEW_YEAR.minusSeconds(89L * 24 * 3600));
        fixture.price(LG, LocalDate.of(2026, 10, 1), lastSeasonGame, 10_500L, new BigDecimal("5.00"));
        snapshotRepository.save(new RankSnapshot(league.leagueId(), user.getId(), member().getId(),
                LocalDate.of(2026, 12, 31), 1_050_000, new BigDecimal("5.00"), 1, clock.instant()));

        resetService.resetIfNeeded(clock.instant());

        League entity = leagueRepository.findById(league.leagueId()).orElseThrow();
        LeagueRanking ranking = rankingService.rankingOf(entity);
        assertThat(ranking.basis()).isEqualTo(RankBasis.LIVE);
        assertThat(ranking.rowOf(user.getId()).orElseThrow().returnPct()).isEqualByComparingTo("0.00");

        TeamDetailView detail = marketQueryService.teamDetail(user.getId(), LG, league.leagueId());
        assertThat(detail.series()).hasSize(1);
        assertThat(detail.series().get(0).gameDate()).isEqualTo(JAN_1);
        assertThat(detail.series().get(0).price()).isEqualTo(10_000L);
        assertThat(detail.lastGame()).as("지난 시즌 경기는 마지막 경기로 보이지 않는다").isNull();

        TeamsView teams = marketQueryService.teams(user.getId(), Optional.empty());
        TeamRowView lg = teams.teams().stream().filter(t -> t.teamId().equals(LG)).findFirst().orElseThrow();
        assertThat(lg.price()).isEqualTo(10_000L);
        assertThat(lg.changeAmount()).as("개막가는 지난 시즌 마지막 값과 비교하지 않는다").isZero();
        assertThat(lg.changePct()).isEqualByComparingTo("0");
        assertThat(teams.priceAsOf()).as("새 시즌 정산 전").isNull();
    }
}
