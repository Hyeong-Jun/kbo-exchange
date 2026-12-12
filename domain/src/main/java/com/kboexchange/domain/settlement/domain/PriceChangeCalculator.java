package com.kboexchange.domain.settlement.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * 경기 결과로 기준가와 배당을 계산한다(docs/api/settlement.md '가격과 배당 계산'). 스프링과 DB를 모르는 순수 계산이라
 * 정산 배치와 시즌 시뮬레이터가 같은 클래스를 쓴다.
 *
 * <ul>
 *   <li>이긴 구단 변동률 = min(최대, 승리 + max(0, 점수 차 − 시작 점수 차 + 1) × 1점당). 진 구단은 같은 크기로 음수, 무승부 0.</li>
 *   <li>새 기준가 = 경기 전 기준가 × (1 + 변동률 ÷ 100), 1P 미만 반올림(HALF_UP).</li>
 *   <li>주당 배당 = floor(이긴 구단의 경기 전 기준가 × 배당률 ÷ 100). 화면의 '주당 배당'과 받은 배당이 맞도록 주당에서 버린다.</li>
 * </ul>
 */
public final class PriceChangeCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final PriceRuleValues rule;

    public PriceChangeCalculator(PriceRuleValues rule) {
        this.rule = Objects.requireNonNull(rule, "rule");
    }

    public PriceRuleValues rule() {
        return rule;
    }

    /**
     * 이긴 구단의 변동률(%). 소수 둘째 자리.
     *
     * @param margin 점수 차. 1 이상
     */
    public BigDecimal winChangePct(int margin) {
        if (margin < 1) {
            throw new IllegalArgumentException("이긴 경기의 점수 차는 1 이상이어야 합니다: " + margin);
        }
        int steps = Math.max(0, margin - rule.marginThresholdRuns() + 1);
        BigDecimal pct = rule.winChangePct().add(rule.marginStepPct().multiply(BigDecimal.valueOf(steps)));
        return pct.min(rule.maxChangePct()).setScale(2, RoundingMode.HALF_UP);
    }

    /** 변동률을 적용한 새 기준가. 1P 미만 반올림(HALF_UP). 예: 12,480 × 1.02 = 12,729.6 → 12,730. */
    public static long applyChange(long priceBefore, BigDecimal changePct) {
        if (priceBefore <= 0) {
            throw new IllegalArgumentException("경기 전 기준가는 0보다 커야 합니다: " + priceBefore);
        }
        BigDecimal factor = BigDecimal.ONE.add(changePct.divide(HUNDRED));
        return BigDecimal.valueOf(priceBefore).multiply(factor).setScale(0, RoundingMode.HALF_UP).longValueExact();
    }

    /** 주당 배당(P). 이긴 구단의 경기 전 기준가 기준, 1P 미만 버림. 예: 12,480 × 0.2% = 24.96 → 24. */
    public long dividendPerShare(long winnerPriceBefore) {
        return BigDecimal.valueOf(winnerPriceBefore)
                .multiply(rule.dividendPct())
                .divide(HUNDRED)
                .setScale(0, RoundingMode.FLOOR)
                .longValueExact();
    }

    /** 한 경기의 결과. 두 구단의 새 기준가와 변동률, 주당 배당. */
    public Outcome outcome(long homePriceBefore, long awayPriceBefore, int homeScore, int awayScore) {
        if (homeScore < 0 || awayScore < 0) {
            throw new IllegalArgumentException("점수는 0 이상이어야 합니다: " + homeScore + ":" + awayScore);
        }
        if (homeScore == awayScore) {
            BigDecimal zero = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
            return new Outcome(Winner.DRAW, zero, zero, homePriceBefore, awayPriceBefore, 0);
        }
        BigDecimal pct = winChangePct(Math.abs(homeScore - awayScore));
        boolean homeWins = homeScore > awayScore;
        BigDecimal homePct = homeWins ? pct : pct.negate();
        BigDecimal awayPct = homeWins ? pct.negate() : pct;
        long dividend = dividendPerShare(homeWins ? homePriceBefore : awayPriceBefore);
        return new Outcome(homeWins ? Winner.HOME : Winner.AWAY, homePct, awayPct,
                applyChange(homePriceBefore, homePct), applyChange(awayPriceBefore, awayPct), dividend);
    }

    /** 어느 쪽이 이겼는지. */
    public enum Winner {
        HOME,
        AWAY,
        DRAW
    }

    /**
     * 한 경기 결과.
     *
     * @param homeChangePct    홈 변동률(%). 부호 있음
     * @param awayChangePct    원정 변동률(%). 부호 있음
     * @param dividendPerShare 이긴 구단 주당 배당(P). 무승부 0
     */
    public record Outcome(Winner winner,
                          BigDecimal homeChangePct,
                          BigDecimal awayChangePct,
                          long homePriceAfter,
                          long awayPriceAfter,
                          long dividendPerShare) {
    }
}
