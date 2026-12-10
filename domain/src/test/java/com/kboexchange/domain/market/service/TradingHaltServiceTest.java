package com.kboexchange.domain.market.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.market.GameFixture;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.HaltReason;
import com.kboexchange.domain.market.domain.TradingHalt;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 거래 마감 규칙(docs/api/market.md '규칙', docs/screens.md 핵심 규칙 '거래 마감')을 실제 DDL 위에서 확인한다.
 * 구단 ID 는 V4 seed(1~10). 테스트마다 다른 구단을 써서 서로 섞이지 않게 한다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class TradingHaltServiceTest {

    private static final long LG = 1;
    private static final long OB = 2;
    private static final long SSG = 3;
    private static final long KT = 4;
    private static final long SS = 5;
    private static final long NC = 6;
    private static final long LT = 7;
    private static final long HH = 8;
    private static final long KIA = 9;
    private static final long WO = 10;

    @Autowired
    private TradingHaltService haltService;
    @Autowired
    private MarketProperties properties;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;

    private GameFixture fixture;
    private Instant now;

    @BeforeEach
    void setUp() {
        fixture = new GameFixture(jdbc);
        now = clock.instant();
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
    }

    @Test
    @DisplayName("오늘 경기가 없거나 아직 시작 전이면 열려 있다")
    void openBeforeGameStarts() {
        fixture.todayGame(now, now.plus(Duration.ofHours(1)), LG, OB, GameStatus.SCHEDULED);

        assertThat(haltService.haltFor(LG, now)).isEqualTo(TradingHalt.OPEN);
        assertThat(haltService.haltFor(OB, now)).isEqualTo(TradingHalt.OPEN);
        assertThat(haltService.haltFor(SSG, now)).isEqualTo(TradingHalt.OPEN);
    }

    @Test
    @DisplayName("시작 시각이 지나면 상태가 SCHEDULED 로 남아 있어도 경기 중으로 마감한다")
    void haltedOnceStarted() {
        fixture.todayGame(now, now.minus(Duration.ofMinutes(1)), SSG, KT, GameStatus.SCHEDULED);

        assertThat(haltService.haltFor(SSG, now)).isEqualTo(TradingHalt.of(HaltReason.IN_GAME));
        assertThat(haltService.haltFor(KT, now)).isEqualTo(TradingHalt.of(HaltReason.IN_GAME));
    }

    @Test
    @DisplayName("진행 중은 IN_GAME, 끝나고 정산 대기는 SETTLING, 허용 시간을 넘기면 SETTLEMENT_DELAYED")
    void reasonsFollowGameProgress() {
        Instant started = now.minus(Duration.ofHours(3));
        fixture.todayGame(now, started, SS, NC, GameStatus.IN_PROGRESS);
        assertThat(haltService.haltFor(SS, now).reason()).isEqualTo(HaltReason.IN_GAME);

        Duration allowance = properties.settlementDelayAllowance();
        fixture.game(KoreaTime.dateOf(now), started, LT, HH, 0, GameStatus.FINAL, 5, 3,
                now.minus(allowance).plus(Duration.ofMinutes(5)), null);
        assertThat(haltService.haltFor(LT, now).reason()).isEqualTo(HaltReason.SETTLING);

        fixture.game(KoreaTime.dateOf(now), started, KIA, WO, 0, GameStatus.FINAL, 2, 7,
                now.minus(allowance).minus(Duration.ofMinutes(1)), null);
        assertThat(haltService.haltFor(KIA, now).reason()).isEqualTo(HaltReason.SETTLEMENT_DELAYED);
        assertThat(haltService.haltFor(WO, now).reason()).isEqualTo(HaltReason.SETTLEMENT_DELAYED);
    }

    @Test
    @DisplayName("정산이 끝났거나 취소가 확정되면 바로 연다")
    void openAfterSettlementOrCancel() {
        Instant started = now.minus(Duration.ofHours(4));
        fixture.game(KoreaTime.dateOf(now), started, LG, SSG, 0, GameStatus.FINAL, 1, 0,
                now.minus(Duration.ofHours(1)), now.minus(Duration.ofMinutes(50)));
        fixture.todayGame(now, started, OB, KT, GameStatus.CANCELED);

        assertThat(haltService.haltFor(LG, now)).isEqualTo(TradingHalt.OPEN);
        assertThat(haltService.haltFor(SSG, now)).isEqualTo(TradingHalt.OPEN);
        assertThat(haltService.haltFor(OB, now)).isEqualTo(TradingHalt.OPEN);
        assertThat(haltService.haltFor(KT, now)).isEqualTo(TradingHalt.OPEN);
    }

    @Test
    @DisplayName("중단된 경기는 날짜가 지나도 정산될 때까지 마감이 이어진다")
    void suspendedGameKeepsHaltAcrossDays() {
        fixture.game(KoreaTime.dateOf(now).minusDays(3), now.minus(Duration.ofDays(3)), SS, LT, 0,
                GameStatus.SUSPENDED, 3, 3, null, null);

        assertThat(haltService.haltFor(SS, now)).isEqualTo(TradingHalt.of(HaltReason.IN_GAME));
        assertThat(haltService.haltFor(LT, now)).isEqualTo(TradingHalt.of(HaltReason.IN_GAME));
        assertThat(haltService.haltFor(NC, now)).isEqualTo(TradingHalt.OPEN);
    }

    @Test
    @DisplayName("더블헤더는 첫 경기가 정산돼도 둘째 경기가 정산될 때까지 마감이다")
    void doubleHeaderStaysHaltedUntilSecondSettled() {
        Instant first = now.minus(Duration.ofHours(5));
        fixture.game(KoreaTime.dateOf(now), first, HH, KIA, 1, GameStatus.FINAL, 4, 2,
                now.minus(Duration.ofHours(2)), now.minus(Duration.ofHours(1)));
        fixture.game(KoreaTime.dateOf(now), now.plus(Duration.ofMinutes(30)), HH, KIA, 2, GameStatus.SCHEDULED,
                null, null, null, null);

        assertThat(haltService.haltFor(HH, now)).isEqualTo(TradingHalt.of(HaltReason.IN_GAME));
        assertThat(haltService.haltFor(KIA, now).halted()).isTrue();
    }

    @Test
    @DisplayName("여러 구단을 한 번에 판정하면 경기가 없는 구단도 OPEN 으로 들어 있다")
    void haltsForCoversEveryTeam() {
        fixture.todayGame(now, now.minus(Duration.ofMinutes(10)), WO, NC, GameStatus.IN_PROGRESS);

        Map<Long, TradingHalt> halts = haltService.haltsFor(List.of(LG, OB, NC, WO), now);

        assertThat(halts).hasSize(4);
        assertThat(halts.get(LG)).isEqualTo(TradingHalt.OPEN);
        assertThat(halts.get(OB)).isEqualTo(TradingHalt.OPEN);
        assertThat(halts.get(NC)).isEqualTo(TradingHalt.of(HaltReason.IN_GAME));
        assertThat(halts.get(WO)).isEqualTo(TradingHalt.of(HaltReason.IN_GAME));
    }
}
