package com.kboexchange.domain.settlement.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 가격·배당 계산(docs/api/settlement.md '가격과 배당 계산')을 초안 규칙 값(V1: 2%, 2점 차부터 0.3%p, 최대 4%, 배당 0.5%)으로
 * 확인한다. 스프링·DB 없이 돈다(시뮬레이터가 같은 클래스를 쓴다).
 */
class PriceChangeCalculatorTest {

    private static final PriceRuleValues DRAFT = new PriceRuleValues(new BigDecimal("2.00"), 2,
            new BigDecimal("0.30"), new BigDecimal("4.00"), new BigDecimal("0.50"));

    private final PriceChangeCalculator calculator = new PriceChangeCalculator(DRAFT);

    @ParameterizedTest(name = "{0}점 차 → {1}%")
    @CsvSource({"1, 2.00", "2, 2.30", "3, 2.60", "7, 3.80", "8, 4.00", "15, 4.00"})
    @DisplayName("이긴 구단 변동률은 점수 차마다 0.3%p씩 늘고 4%에서 멈춘다")
    void winChangeByMargin(int margin, String expected) {
        assertThat(calculator.winChangePct(margin)).isEqualByComparingTo(expected);
        assertThat(calculator.winChangePct(margin).scale()).isEqualTo(2);
    }

    @Test
    @DisplayName("새 기준가는 1P 미만을 반올림한다: 12,480P 승리 2% → 12,730P, 패배 -2% → 12,230P")
    void halfUp() {
        assertThat(PriceChangeCalculator.applyChange(12_480, new BigDecimal("2.00"))).isEqualTo(12_730);
        assertThat(PriceChangeCalculator.applyChange(12_480, new BigDecimal("-2.00"))).isEqualTo(12_230);
        assertThat(PriceChangeCalculator.applyChange(10_000, new BigDecimal("2.30"))).isEqualTo(10_230);
        // .5 는 올린다: 10,025 × 1.02 = 10,225.5 → 10,226
        assertThat(PriceChangeCalculator.applyChange(10_025, new BigDecimal("2.00"))).isEqualTo(10_226);
    }

    @Test
    @DisplayName("주당 배당은 이긴 구단 경기 전 기준가의 0.5%에서 1P 미만을 버린다: 12,480P → 62P, 10주면 620P")
    void dividendFloor() {
        long perShare = calculator.dividendPerShare(12_480);
        assertThat(perShare).isEqualTo(62);
        assertThat(perShare * 10).isEqualTo(620);
        assertThat(calculator.dividendPerShare(10_000)).isEqualTo(50);
        assertThat(calculator.dividendPerShare(199)).isZero();
    }

    @Test
    @DisplayName("한 경기 결과: 홈 승리면 홈 +, 원정 - 같은 크기, 배당은 홈의 경기 전 기준가로")
    void outcomeHomeWin() {
        PriceChangeCalculator.Outcome o = calculator.outcome(12_480, 10_000, 5, 4);

        assertThat(o.winner()).isEqualTo(PriceChangeCalculator.Winner.HOME);
        assertThat(o.homeChangePct()).isEqualByComparingTo("2.00");
        assertThat(o.awayChangePct()).isEqualByComparingTo("-2.00");
        assertThat(o.homePriceAfter()).isEqualTo(12_730);
        assertThat(o.awayPriceAfter()).isEqualTo(9_800);
        assertThat(o.dividendPerShare()).isEqualTo(62);
    }

    @Test
    @DisplayName("원정 승리 8점 차면 상한 4%, 배당은 원정의 경기 전 기준가로")
    void outcomeAwayWinCapped() {
        PriceChangeCalculator.Outcome o = calculator.outcome(10_000, 9_000, 1, 9);

        assertThat(o.winner()).isEqualTo(PriceChangeCalculator.Winner.AWAY);
        assertThat(o.homeChangePct()).isEqualByComparingTo("-4.00");
        assertThat(o.awayChangePct()).isEqualByComparingTo("4.00");
        assertThat(o.homePriceAfter()).isEqualTo(9_600);
        assertThat(o.awayPriceAfter()).isEqualTo(9_360);
        assertThat(o.dividendPerShare()).isEqualTo(45);
    }

    @Test
    @DisplayName("무승부는 두 구단 0%, 가격 그대로, 배당 0")
    void draw() {
        PriceChangeCalculator.Outcome o = calculator.outcome(10_000, 11_000, 3, 3);

        assertThat(o.winner()).isEqualTo(PriceChangeCalculator.Winner.DRAW);
        assertThat(o.homeChangePct()).isEqualByComparingTo("0");
        assertThat(o.awayChangePct()).isEqualByComparingTo("0");
        assertThat(o.homePriceAfter()).isEqualTo(10_000);
        assertThat(o.awayPriceAfter()).isEqualTo(11_000);
        assertThat(o.dividendPerShare()).isZero();
    }

    @Test
    @DisplayName("음수 점수와 0 이하 기준가는 거절한다")
    void rejectsInvalid() {
        assertThatThrownBy(() -> calculator.outcome(10_000, 10_000, -1, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PriceChangeCalculator.applyChange(0, BigDecimal.ONE))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> calculator.winChangePct(0)).isInstanceOf(IllegalArgumentException.class);
    }
}
