package com.kboexchange.domain.order.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.service.LeagueService;
import com.kboexchange.domain.market.GameFixture;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.order.domain.Holding;
import com.kboexchange.domain.order.domain.Order;
import com.kboexchange.domain.order.domain.OrderSide;
import com.kboexchange.domain.order.domain.OrderStatus;
import com.kboexchange.domain.order.domain.RejectReason;
import com.kboexchange.domain.order.dto.OrderResult;
import com.kboexchange.domain.order.dto.PlaceOrderCommand;
import com.kboexchange.domain.order.repository.HoldingRepository;
import com.kboexchange.domain.order.repository.OrderRepository;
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
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 주문 규칙(docs/api/market.md '주문', docs/screens.md ORD-01 완료 기준)을 실제 DDL 위에서 확인한다.
 * 기준가는 V4 seed 의 개막가 10,000P 다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class OrderServiceTest {

    private static final long OPENING_PRICE = 10_000L;
    private static final long SSG = 3;
    private static final long KT = 4;

    @Autowired
    private OrderService orderService;
    @Autowired
    private LeagueService leagueService;
    @Autowired
    private LeagueMemberRepository memberRepository;
    @Autowired
    private HoldingRepository holdingRepository;
    @Autowired
    private OrderRepository orderRepository;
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
        leagueId = leagueService.create(user.getId(), "주문 테스트 리그").leagueId();
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
        // 리그를 지우면 멤버·보유·주문은 FK CASCADE 로 함께 지워진다.
        jdbc.sql("DELETE FROM tb_leagues WHERE id = :id").param("id", leagueId).update();
        jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", user.getId()).update();
    }

    private PlaceOrderCommand order(OrderSide side, int qty, long teamId, Long expectedPrice) {
        return new PlaceOrderCommand(user.getId(), leagueId, teamId, side, qty, UUID.randomUUID().toString(), expectedPrice);
    }

    private LeagueMember member() {
        return memberRepository.findByLeagueIdAndUserId(leagueId, user.getId()).orElseThrow();
    }

    private Holding holding(long teamId) {
        return holdingRepository.findByLeagueMemberIdAndTeamId(member().getId(), teamId).orElseThrow();
    }

    // ---- 체결 ----

    @Test
    @DisplayName("매수가 체결되면 현금이 줄고 보유가 생기고 FILLED 주문에 체결 뒤 현금·수량이 남는다")
    void buyFills() {
        OrderResult result = orderService.place(order(OrderSide.BUY, 10, SSG, OPENING_PRICE));

        assertThat(result.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(result.price()).isEqualTo(OPENING_PRICE);
        assertThat(result.amount()).isEqualTo(100_000L);
        assertThat(result.cashAfter()).isEqualTo(900_000L);
        assertThat(result.qtyAfter()).isEqualTo(10);
        assertThat(result.rejectReason()).isNull();

        assertThat(member().getCash()).isEqualTo(900_000L);
        Holding holding = holding(SSG);
        assertThat(holding.getQty()).isEqualTo(10);
        assertThat(holding.getAvgBuyPrice()).isEqualTo(OPENING_PRICE);

        Order saved = orderRepository.findById(result.orderId()).orElseThrow();
        assertThat(saved.getClientOrderId()).isEqualTo(result.clientOrderId());
        assertThat(saved.getLeagueMemberId()).isEqualTo(member().getId());
        assertThat(saved.getCashAfter()).isEqualTo(900_000L);
    }

    @Test
    @DisplayName("매도가 체결되면 현금이 돌아오고, 전부 팔면 보유 행이 지워진다")
    void sellFillsAndEmptiesHolding() {
        orderService.place(order(OrderSide.BUY, 10, SSG, null));

        OrderResult partial = orderService.place(order(OrderSide.SELL, 4, SSG, null));
        assertThat(partial.status()).isEqualTo(OrderStatus.FILLED);
        assertThat(partial.cashAfter()).isEqualTo(940_000L);
        assertThat(partial.qtyAfter()).isEqualTo(6);
        assertThat(holding(SSG).getQty()).isEqualTo(6);
        assertThat(holding(SSG).getAvgBuyPrice()).isEqualTo(OPENING_PRICE);

        OrderResult rest = orderService.place(order(OrderSide.SELL, 6, SSG, null));
        assertThat(rest.qtyAfter()).isZero();
        assertThat(rest.cashAfter()).isEqualTo(1_000_000L);
        assertThat(holdingRepository.findByLeagueMemberIdAndTeamId(member().getId(), SSG)).isEmpty();
    }

    @Test
    @DisplayName("다른 가격으로 더 사면 평균 매수가는 가중 평균을 1P 미만 내림한 값이다")
    void averageBuyPriceFloors() {
        orderService.place(order(OrderSide.BUY, 3, KT, null));
        fixture.price(KT, KoreaTime.dateOf(clock.instant()), null, 10_333L, new BigDecimal("3.33"));

        OrderResult result = orderService.place(order(OrderSide.BUY, 2, KT, 10_333L));

        assertThat(result.status()).isEqualTo(OrderStatus.FILLED);
        // (3 × 10,000 + 2 × 10,333) ÷ 5 = 10,133.2 → 10,133
        assertThat(holding(KT).getAvgBuyPrice()).isEqualTo(10_133L);
        assertThat(holding(KT).getQty()).isEqualTo(5);
    }

    // ---- 거절 ----

    @Test
    @DisplayName("현금이 모자라면 INSUFFICIENT_CASH 로 거절하고 현금·보유를 바꾸지 않되 주문은 남긴다")
    void rejectsInsufficientCash() {
        OrderResult result = orderService.place(order(OrderSide.BUY, 101, SSG, null));

        assertThat(result.status()).isEqualTo(OrderStatus.REJECTED);
        assertThat(result.rejectReason()).isEqualTo(RejectReason.INSUFFICIENT_CASH);
        assertThat(result.message()).isNotBlank();
        assertThat(result.price()).isEqualTo(OPENING_PRICE);
        assertThat(result.cashAfter()).isNull();
        assertThat(member().getCash()).isEqualTo(1_000_000L);
        assertThat(holdingRepository.findByLeagueMemberIdAndTeamId(member().getId(), SSG)).isEmpty();

        Order saved = orderRepository.findById(result.orderId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(OrderStatus.REJECTED);
        assertThat(saved.getRejectReason()).isEqualTo(RejectReason.INSUFFICIENT_CASH);
    }

    @Test
    @DisplayName("보유보다 많이 팔면 INSUFFICIENT_QTY, 1주 미만은 INVALID_QTY")
    void rejectsBadQuantities() {
        orderService.place(order(OrderSide.BUY, 2, SSG, null));

        assertThat(orderService.place(order(OrderSide.SELL, 3, SSG, null)).rejectReason())
                .isEqualTo(RejectReason.INSUFFICIENT_QTY);
        assertThat(orderService.place(order(OrderSide.SELL, 1, KT, null)).rejectReason())
                .isEqualTo(RejectReason.INSUFFICIENT_QTY);
        assertThat(orderService.place(order(OrderSide.BUY, 0, SSG, null)).rejectReason())
                .isEqualTo(RejectReason.INVALID_QTY);
        assertThat(holding(SSG).getQty()).isEqualTo(2);
    }

    @Test
    @DisplayName("경기가 시작된 구단은 TRADING_CLOSED 로 거절한다(ORD-01 완료 기준: 시작 1초 뒤 주문은 거절)")
    void rejectsWhenTradingClosed() {
        Instant now = clock.instant();
        fixture.todayGame(now, now.minus(Duration.ofSeconds(1)), SSG, KT, GameStatus.SCHEDULED);

        OrderResult result = orderService.place(order(OrderSide.BUY, 1, SSG, null));

        assertThat(result.rejectReason()).isEqualTo(RejectReason.TRADING_CLOSED);
        assertThat(member().getCash()).isEqualTo(1_000_000L);
    }

    @Test
    @DisplayName("시트에서 본 기준가와 지금 기준가가 다르면 PRICE_CHANGED 로 거절하고 지금 기준가를 알려 준다")
    void rejectsPriceChanged() {
        OrderResult result = orderService.place(order(OrderSide.BUY, 1, SSG, 9_900L));

        assertThat(result.rejectReason()).isEqualTo(RejectReason.PRICE_CHANGED);
        assertThat(result.price()).isEqualTo(OPENING_PRICE);
    }

    @Test
    @DisplayName("리그 멤버가 아니면 주문할 수 없다")
    void rejectsNonMember() {
        User stranger = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        try {
            assertThatThrownBy(() -> orderService.place(new PlaceOrderCommand(stranger.getId(), leagueId, SSG,
                    OrderSide.BUY, 1, UUID.randomUUID().toString(), null)))
                    .isInstanceOf(NotLeagueMemberException.class);
        } finally {
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", stranger.getId()).update();
        }
    }

    // ---- 멱등과 동시성 ----

    @Test
    @DisplayName("같은 clientOrderId 로 두 번 보내면 체결은 1건이고 두 번째도 같은 결과를 준다")
    void sameClientOrderIdIsIdempotent() {
        PlaceOrderCommand cmd = order(OrderSide.BUY, 5, SSG, null);

        OrderResult first = orderService.place(cmd);
        OrderResult second = orderService.place(cmd);

        assertThat(second).isEqualTo(first);
        assertThat(member().getCash()).isEqualTo(950_000L);
        assertThat(holding(SSG).getQty()).isEqualTo(5);
        assertThat(orderRepository.findByClientOrderId(cmd.clientOrderId())).isPresent();
    }

    @Test
    @DisplayName("같은 멤버의 동시 매수는 멤버 행 잠금으로 줄을 서서 잔고가 두 번 쓰이지 않는다")
    void concurrentBuysDoNotDoubleSpend() throws Exception {
        // 각 600,000P. 둘 다 체결되면 1,200,000P 로 잔고(1,000,000P)를 넘는다.
        int threads = 2;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<OrderResult>> futures = List.of(
                    pool.submit(() -> {
                        ready.countDown();
                        go.await();
                        return orderService.place(order(OrderSide.BUY, 60, SSG, null));
                    }),
                    pool.submit(() -> {
                        ready.countDown();
                        go.await();
                        return orderService.place(order(OrderSide.BUY, 60, KT, null));
                    }));
            ready.await(5, TimeUnit.SECONDS);
            go.countDown();

            long filled = futures.stream().map(f -> {
                try {
                    return f.get(30, TimeUnit.SECONDS);
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            }).filter(OrderResult::isFilled).count();

            assertThat(filled).isEqualTo(1);
            assertThat(member().getCash()).isEqualTo(400_000L);
        } finally {
            pool.shutdownNow();
        }
    }
}
