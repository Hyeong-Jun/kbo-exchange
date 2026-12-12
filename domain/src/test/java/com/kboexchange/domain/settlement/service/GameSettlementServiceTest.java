package com.kboexchange.domain.settlement.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.dto.LeagueCreated;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.service.LeagueService;
import com.kboexchange.domain.market.GameFixture;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.HaltReason;
import com.kboexchange.domain.market.domain.TradingHalt;
import com.kboexchange.domain.market.service.TradingHaltService;
import com.kboexchange.domain.order.domain.OrderSide;
import com.kboexchange.domain.order.domain.OrderStatus;
import com.kboexchange.domain.order.dto.OrderResult;
import com.kboexchange.domain.order.dto.PlaceOrderCommand;
import com.kboexchange.domain.order.service.OrderService;
import com.kboexchange.domain.settlement.domain.AlreadySettledException;
import com.kboexchange.domain.settlement.domain.GameSettlement;
import com.kboexchange.domain.settlement.domain.SettlementSource;
import com.kboexchange.domain.settlement.dto.ManualResultCommand;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 정산(docs/api/settlement.md '정산 흐름', '완료 기준')을 실제 DDL 위에서 확인한다.
 * 기준가는 V4 seed 개막가 10,000P, 규칙은 오늘 경기에 유효한 V8 행(2%, 2점 차부터 0.3%p, 최대 4%, 배당 0.2%).
 * 경기는 테이블에 직접 넣고(수집기 대신), 정산은 서비스로 한다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class GameSettlementServiceTest {

    private static final long LG = 1;
    private static final long OB = 2;
    private static final long SSG = 3;
    private static final long KT = 4;

    @Autowired
    private GameSettlementService settlementService;
    @Autowired
    private ManualResultService manualResultService;
    @Autowired
    private TradingHaltService haltService;
    @Autowired
    private LeagueService leagueService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private LeagueMemberRepository memberRepository;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private GameFixture fixture;
    private final List<Long> userIds = new ArrayList<>();
    private User alice;
    private User bob;
    private LeagueCreated league;

    @BeforeEach
    void setUp() {
        fixture = new GameFixture(jdbc);
        alice = newUser();
        bob = newUser();
        league = leagueService.create(alice.getId(), "정산 테스트");
        leagueService.join(bob.getId(), league.inviteCode());
        // 경기를 넣기 전에 산다(경기가 시작되면 주문이 거절된다).
        buy(alice, LG, 10); // 100,000P
        buy(bob, OB, 5);    // 50,000P
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
        jdbc.sql("DELETE FROM tb_admin_audit_logs WHERE admin_user_id IN (:ids)").param("ids", userIds).update();
        jdbc.sql("DELETE FROM tb_leagues WHERE id = :id").param("id", league.leagueId()).update();
        for (Long id : userIds) {
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", id).update();
        }
        userIds.clear();
    }

    private User newUser() {
        User user = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        userIds.add(user.getId());
        return user;
    }

    private User newAdmin() {
        User admin = newUser();
        jdbc.sql("UPDATE tb_users SET role = 'ADMIN' WHERE id = :id").param("id", admin.getId()).update();
        return admin;
    }

    private void buy(User user, long teamId, int qty) {
        orderService.place(new PlaceOrderCommand(user.getId(), league.leagueId(), teamId, OrderSide.BUY, qty,
                UUID.randomUUID().toString(), null));
    }

    private long cashOf(User user) {
        return member(user).getCash();
    }

    private LeagueMember member(User user) {
        return memberRepository.findByLeagueIdAndUserId(league.leagueId(), user.getId()).orElseThrow();
    }

    /** 오늘(KST) 경기, 3시간 전 시작, 5분 전 종료. */
    private long finishedToday(long home, long away, int homeScore, int awayScore) {
        Instant now = clock.instant();
        return fixture.game(KoreaTime.dateOf(now), now.minus(Duration.ofHours(3)), home, away, 0, GameStatus.FINAL,
                homeScore, awayScore, now.minus(Duration.ofMinutes(5)), null);
    }

    private Map<String, Object> priceRow(long gameId, long teamId) {
        return jdbc.sql("SELECT price, change_pct FROM tb_team_prices WHERE game_id = :g AND team_id = :t")
                .param("g", gameId).param("t", teamId).query().singleRow();
    }

    private long count(String sql, Object... params) {
        JdbcClient.StatementSpec spec = jdbc.sql(sql);
        for (int i = 0; i < params.length; i++) {
            spec = spec.param(i + 1, params[i]);
        }
        return spec.query(Long.class).single();
    }

    private static LocalDateTime utc(Instant instant) {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    @Test
    @DisplayName("종료 경기를 정산하면 가격 행, 멤버 정산 내역, 배당 입금, settled_at 이 한 번에 생기고 거래 정지가 풀린다")
    void settlesOneGame() {
        long gameId = finishedToday(LG, OB, 5, 4); // 1점 차 → ±2%
        Instant now = clock.instant();
        assertThat(haltService.haltFor(LG, now).halted()).isTrue();

        GameSettlementService.SettleDueResult result = settlementService.settleDue(now);

        assertThat(result.settledGameIds()).containsExactly(gameId);
        assertThat(result.skippedGameIds()).isEmpty();
        assertThat(priceRow(gameId, LG)).containsEntry("price", 10_200L);
        assertThat((BigDecimal) priceRow(gameId, LG).get("change_pct")).isEqualByComparingTo("2.00");
        assertThat(priceRow(gameId, OB)).containsEntry("price", 9_800L);
        assertThat((BigDecimal) priceRow(gameId, OB).get("change_pct")).isEqualByComparingTo("-2.00");

        Map<String, Object> settlement = jdbc.sql("SELECT * FROM tb_settlements WHERE game_id = :g")
                .param("g", gameId).query().singleRow();
        assertThat(settlement).containsEntry("winner_team_id", LG)
                .containsEntry("dividend_per_share", 20L)
                .containsEntry("home_price_before", 10_000L)
                .containsEntry("home_price_after", 10_200L)
                .containsEntry("source", "COLLECTOR");
        assertThat(settlement.get("settled_by_user_id")).isNull();

        Map<String, Object> aliceLine = jdbc.sql("""
                        SELECT team_id, qty, price_change_amount, dividend_per_share, dividend_amount
                        FROM tb_member_settlements WHERE user_id = :u""")
                .param("u", alice.getId()).query().singleRow();
        assertThat(aliceLine).containsEntry("team_id", LG).containsEntry("qty", 10)
                .containsEntry("price_change_amount", 2_000L).containsEntry("dividend_amount", 200L);
        Map<String, Object> bobLine = jdbc.sql("""
                        SELECT team_id, qty, price_change_amount, dividend_amount
                        FROM tb_member_settlements WHERE user_id = :u""")
                .param("u", bob.getId()).query().singleRow();
        assertThat(bobLine).containsEntry("team_id", OB).containsEntry("qty", 5)
                .containsEntry("price_change_amount", -1_000L).containsEntry("dividend_amount", 0L);

        assertThat(cashOf(alice)).isEqualTo(900_000L + 200L);
        assertThat(cashOf(bob)).isEqualTo(950_000L);
        assertThat(count("SELECT COUNT(*) FROM tb_games WHERE id = ? AND settled_at IS NOT NULL", gameId)).isEqualTo(1);
        assertThat(haltService.haltFor(LG, now).halted()).isFalse();
        assertThat(haltService.haltFor(OB, now).halted()).isFalse();
    }

    @Test
    @DisplayName("같은 경기는 두 번 정산되지 않는다")
    void settlesOnlyOnce() {
        long gameId = finishedToday(LG, OB, 5, 4);
        Instant now = clock.instant();

        Optional<GameSettlement> first = settlementService.settle(gameId, SettlementSource.COLLECTOR, null, now);
        Optional<GameSettlement> second = settlementService.settle(gameId, SettlementSource.COLLECTOR, null, now);
        GameSettlementService.SettleDueResult batch = settlementService.settleDue(now);

        assertThat(first).isPresent();
        assertThat(second).isEmpty();
        assertThat(batch.settledGameIds()).isEmpty();
        assertThat(count("SELECT COUNT(*) FROM tb_settlements WHERE game_id = ?", gameId)).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM tb_team_prices WHERE game_id = ?", gameId)).isEqualTo(2);
        assertThat(cashOf(alice)).isEqualTo(900_200L);
    }

    @Test
    @DisplayName("더블헤더: 1차전 결과가 이상하면 2차전도 기다리고, 1차전이 고쳐지면 순서대로 정산해 2차전은 1차전 뒤 가격에서 시작한다")
    void doubleHeaderOrder() {
        Instant now = clock.instant();
        LocalDate today = KoreaTime.dateOf(now);
        long first = fixture.game(today, now.minus(Duration.ofHours(7)), LG, OB, 1, GameStatus.FINAL, null, null,
                now.minus(Duration.ofHours(4)), null); // 점수가 아직 없다
        long second = fixture.game(today, now.minus(Duration.ofHours(3)), LG, OB, 2, GameStatus.FINAL, 3, 1,
                now.minus(Duration.ofMinutes(10)), null);
        long other = fixture.game(today, now.minus(Duration.ofHours(3)), SSG, KT, 0, GameStatus.FINAL, 2, 1,
                now.minus(Duration.ofMinutes(20)), null);

        GameSettlementService.SettleDueResult blocked = settlementService.settleDue(now);

        assertThat(blocked.settledGameIds()).containsExactly(other);
        assertThat(blocked.skippedGameIds()).containsExactly(first, second);
        assertThat(haltService.haltFor(LG, now).halted()).isTrue();

        jdbc.sql("UPDATE tb_games SET home_score = 1, away_score = 2 WHERE id = :id").param("id", first).update();
        GameSettlementService.SettleDueResult fixed = settlementService.settleDue(now);

        assertThat(fixed.settledGameIds()).containsExactly(first, second);
        assertThat(priceRow(first, LG)).containsEntry("price", 9_800L);   // 1점 차 패배 -2%
        assertThat(priceRow(second, LG)).containsEntry("price", 10_025L); // 9,800 × 1.023 = 10,025.4 → 10,025
        assertThat(jdbc.sql("SELECT home_price_before FROM tb_settlements WHERE game_id = :g").param("g", second)
                .query(Long.class).single()).isEqualTo(9_800L);
        assertThat(haltService.haltFor(LG, now).halted()).isFalse();
    }

    @Test
    @DisplayName("서스펜디드 경기는 날짜가 지나도 재개 경기가 정산될 때까지 거래를 막는다")
    void suspendedHaltsUntilResumedGameSettles() {
        Instant now = clock.instant();
        LocalDate yesterday = KoreaTime.dateOf(now).minusDays(1);
        long gameId = fixture.game(yesterday, now.minus(Duration.ofDays(1)), LG, OB, 0, GameStatus.SUSPENDED, 2, 1,
                null, null);

        TradingHalt halt = haltService.haltFor(LG, now);
        assertThat(halt.halted()).isTrue();
        assertThat(halt.reason()).isEqualTo(HaltReason.IN_GAME);
        assertThat(settlementService.settleDue(now).settledGameIds()).isEmpty();

        // 재개 경기가 끝났다.
        jdbc.sql("UPDATE tb_games SET status = 'FINAL', home_score = 4, away_score = 2, final_at = :at WHERE id = :id")
                .param("at", utc(now.minus(Duration.ofMinutes(3)))).param("id", gameId).update();
        assertThat(settlementService.settleDue(now).settledGameIds()).containsExactly(gameId);
        assertThat(haltService.haltFor(LG, now).halted()).isFalse();
    }

    @Test
    @DisplayName("취소된 경기는 정산하지 않고 거래를 바로 다시 연다")
    void canceledReopensImmediately() {
        Instant now = clock.instant();
        long gameId = fixture.game(KoreaTime.dateOf(now), now.minus(Duration.ofHours(1)), LG, OB, 0,
                GameStatus.CANCELED, null, null, null, null);

        assertThat(haltService.haltFor(LG, now).halted()).isFalse();
        assertThat(settlementService.settleDue(now).settledGameIds()).isEmpty();
        assertThat(count("SELECT COUNT(*) FROM tb_settlements WHERE game_id = ?", gameId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM tb_team_prices WHERE game_id = ?", gameId)).isZero();
    }

    @Test
    @DisplayName("운영자 수동 입력과 배치가 같은 경기를 동시에 정산하면 한쪽만 정산되고 다른 쪽은 409(이미 정산) 또는 건너뜀")
    void concurrentManualAndBatch() throws Exception {
        long gameId = finishedToday(LG, OB, 5, 4);
        User admin = newAdmin();
        Instant now = clock.instant();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Boolean> batch = () -> {
                start.await();
                return settlementService.settle(gameId, SettlementSource.COLLECTOR, null, now).isPresent();
            };
            Callable<Boolean> manual = () -> {
                start.await();
                try {
                    manualResultService.input(new ManualResultCommand(admin.getId(), gameId, GameStatus.FINAL, 5, 4,
                            "203.0.113.7"), now);
                    return true;
                } catch (AlreadySettledException e) {
                    return false;
                }
            };
            Future<Boolean> batchResult = pool.submit(batch);
            Future<Boolean> manualResult = pool.submit(manual);
            start.countDown();

            boolean batchWon = batchResult.get(30, TimeUnit.SECONDS);
            boolean manualWon = manualResult.get(30, TimeUnit.SECONDS);
            assertThat(batchWon ^ manualWon).as("정확히 한쪽만 정산").isTrue();
            assertThat(count("SELECT COUNT(*) FROM tb_settlements WHERE game_id = ?", gameId)).isEqualTo(1);
            assertThat(count("SELECT COUNT(*) FROM tb_team_prices WHERE game_id = ?", gameId)).isEqualTo(2);
            assertThat(cashOf(alice)).isEqualTo(900_200L);
            assertThat(count("SELECT COUNT(*) FROM tb_admin_audit_logs WHERE target_id = ?", gameId))
                    .isEqualTo(manualWon ? 1 : 0);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("수동 정산은 source=ADMIN, 운영자 ID, 바꾸기 전·후와 IP 를 감사 기록에 남긴다")
    void manualSettlementAudit() {
        Instant now = clock.instant();
        long gameId = fixture.game(KoreaTime.dateOf(now), now.minus(Duration.ofHours(3)), LG, OB, 0,
                GameStatus.IN_PROGRESS, 3, 3, null, null);
        User admin = newAdmin();

        var outcome = manualResultService.input(new ManualResultCommand(admin.getId(), gameId, GameStatus.FINAL, 2, 6,
                "203.0.113.7"), now);

        assertThat(outcome.settled()).isTrue();
        assertThat(outcome.homePrice()).isEqualTo(9_710L);  // 4점 차 패배 -2.9%
        assertThat(outcome.awayPrice()).isEqualTo(10_290L);
        assertThat(outcome.dividendPerShare()).isEqualTo(20L);
        Map<String, Object> settlement = jdbc.sql("SELECT source, settled_by_user_id FROM tb_settlements WHERE game_id = :g")
                .param("g", gameId).query().singleRow();
        assertThat(settlement).containsEntry("source", "ADMIN").containsEntry("settled_by_user_id", admin.getId());
        Map<String, Object> audit = jdbc.sql("SELECT * FROM tb_admin_audit_logs WHERE target_id = :g")
                .param("g", gameId).query().singleRow();
        assertThat(audit).containsEntry("admin_user_id", admin.getId())
                .containsEntry("action", "GAME_RESULT_INPUT")
                .containsEntry("target_type", "GAME")
                .containsEntry("ip", "203.0.113.7");
        assertThat((String) audit.get("detail")).contains("\"before\":{\"status\":\"IN_PROGRESS\",\"homeScore\":3")
                .contains("\"after\":{\"status\":\"FINAL\",\"homeScore\":2,\"awayScore\":6");
    }

    @Test
    @DisplayName("그날 마지막 경기가 끝나면 순위 스냅샷이 생기고, 그 뒤 수동 정산이 있으면 덮어쓴다")
    void snapshotAfterLastGameAndOverwrite() {
        User carol = newUser();
        leagueService.join(carol.getId(), league.inviteCode());
        buy(carol, SSG, 10);
        Instant now = clock.instant();
        LocalDate today = KoreaTime.dateOf(now);
        long lgGame = finishedToday(LG, OB, 5, 4);
        long ssgGame = fixture.game(today, now.minus(Duration.ofHours(3)), SSG, KT, 0, GameStatus.IN_PROGRESS, 1, 0,
                null, null);

        settlementService.settleDue(now);
        assertThat(count("SELECT COUNT(*) FROM tb_rank_snapshots WHERE league_id = ? AND kst_date = ?",
                league.leagueId(), today)).as("SSG 경기가 아직이라 스냅샷 없음").isZero();

        // 출처가 SSG 경기를 취소로 보냈다 → 그날 경기가 다 끝났다.
        User admin = newAdmin();
        manualResultService.input(new ManualResultCommand(admin.getId(), ssgGame, GameStatus.CANCELED, null, null,
                "203.0.113.7"), now);
        assertThat(count("SELECT COUNT(*) FROM tb_games WHERE id = ? AND manual_canceled_at IS NOT NULL", ssgGame))
                .as("수동 취소 표시(수집기가 같은 날 상태로 되돌리지 않게)").isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM tb_rank_snapshots WHERE league_id = ? AND kst_date = ?",
                league.leagueId(), today)).isEqualTo(3);
        assertThat(snapshotReturn(carol, today)).isEqualByComparingTo("0.00");
        assertThat(snapshotReturn(alice, today)).isEqualByComparingTo("0.22"); // 900,200 + 102,000

        // 운영자가 공식 기록을 보고 SSG 경기 결과를 넣었다 → 다시 찍어 덮어쓴다.
        manualResultService.input(new ManualResultCommand(admin.getId(), ssgGame, GameStatus.FINAL, 3, 2,
                "203.0.113.7"), now);
        assertThat(count("SELECT COUNT(*) FROM tb_rank_snapshots WHERE league_id = ? AND kst_date = ?",
                league.leagueId(), today)).isEqualTo(3);
        assertThat(snapshotReturn(carol, today)).isEqualByComparingTo("0.22"); // 2,000 + 배당 200
        assertThat(count("SELECT COUNT(*) FROM tb_games WHERE id = ? AND manual_canceled_at IS NULL", ssgGame))
                .as("결과를 넣으면 수동 취소 표시가 지워진다").isEqualTo(1);
        assertThat(lgGame).isPositive();
    }

    private BigDecimal snapshotReturn(User user, LocalDate date) {
        return jdbc.sql("SELECT return_pct FROM tb_rank_snapshots WHERE league_id = :l AND user_id = :u AND kst_date = :d")
                .param("l", league.leagueId()).param("u", user.getId()).param("d", date)
                .query(BigDecimal.class).single();
    }

    @Test
    @DisplayName("수동 정산 트랜잭션이 먼저 다른 값을 읽었어도, 그사이 커밋된 같은 구단 앞 경기 정산 뒤 가격에서 시작한다")
    void manualSettlementStartsFromPriceCommittedMeanwhile() {
        Instant now = clock.instant();
        LocalDate today = KoreaTime.dateOf(now);
        long first = fixture.game(today, now.minus(Duration.ofHours(7)), LG, OB, 1, GameStatus.FINAL, 5, 4,
                now.minus(Duration.ofHours(4)), null); // LG 1점 차 승리 → 10,200
        long second = fixture.game(today, now.minus(Duration.ofHours(3)), LG, OB, 2, GameStatus.IN_PROGRESS, null,
                null, null, null);
        User admin = newAdmin();
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                // 이 트랜잭션의 읽기 스냅샷을 1차전 정산 전에 만든다(MariaDB 기본 REPEATABLE READ).
                assertThat(jdbc.sql("SELECT price FROM tb_team_prices WHERE team_id = :t ORDER BY id DESC LIMIT 1")
                        .param("t", LG).query(Long.class).single()).isEqualTo(10_000L);
                // 그사이 다른 트랜잭션(배치)이 1차전을 정산하고 커밋한다.
                await(pool.submit(() -> settlementService.settle(first, SettlementSource.COLLECTOR, null, now)));
                // 같은 트랜잭션에서 운영자가 2차전 결과를 넣는다.
                manualResultService.input(new ManualResultCommand(admin.getId(), second, GameStatus.FINAL, 3, 1,
                        "203.0.113.7"), now);
            });
        } finally {
            pool.shutdownNow();
        }

        assertThat(jdbc.sql("SELECT home_price_before FROM tb_settlements WHERE game_id = :g").param("g", second)
                .query(Long.class).single()).isEqualTo(10_200L);
        assertThat(priceRow(second, LG)).containsEntry("price", 10_435L); // 10,200 × 1.023 = 10,434.6 → 10,435
        assertThat(cashOf(alice)).isEqualTo(900_400L); // 900,000 + 10주 × 20P + 10주 × 20P(10,200 × 0.2% = 20.4 → 20)
    }

    @Test
    @DisplayName("정산은 멤버를 구단보다 먼저 잠그므로, 같은 멤버가 거래 정지된 구단에 낸 주문(거절도 저장)과 겹쳐도 교착 없이 둘 다 끝난다")
    void settlementAndRejectedOrderDoNotDeadlock() throws Exception {
        long gameId = finishedToday(LG, OB, 5, 4);
        Instant now = clock.instant();
        CountDownLatch memberLocked = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // 주문: 멤버 행을 잠근 채(주문 흐름 첫 단계) 잠시 기다렸다가 LG 매수 → 거래 정지라 거절 행을 넣는다.
            // 주문 행의 구단 FK 확인이 tb_teams(LG) 행에 공유 잠금을 건다.
            Future<OrderResult> order = pool.submit(() -> new TransactionTemplate(transactionManager).execute(status -> {
                memberRepository.findByLeagueIdAndUserIdForUpdate(league.leagueId(), alice.getId()).orElseThrow();
                memberLocked.countDown();
                pause(Duration.ofMillis(500)); // 정산이 잠금을 기다리기 시작할 시간
                return orderService.place(new PlaceOrderCommand(alice.getId(), league.leagueId(), LG, OrderSide.BUY,
                        1, UUID.randomUUID().toString(), null));
            }));
            Future<Optional<GameSettlement>> settle = pool.submit(() -> {
                memberLocked.await();
                return settlementService.settle(gameId, SettlementSource.COLLECTOR, null, now);
            });

            assertThat(order.get(30, TimeUnit.SECONDS).status()).isEqualTo(OrderStatus.REJECTED);
            assertThat(settle.get(30, TimeUnit.SECONDS)).isPresent();
        } finally {
            pool.shutdownNow();
        }
        assertThat(cashOf(alice)).isEqualTo(900_200L);
    }

    private static <T> T await(Future<T> future) {
        try {
            return future.get(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void pause(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
