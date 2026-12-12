package com.kboexchange.domain.settlement.domain;

import com.kboexchange.domain.market.domain.PriceRule;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * 가격·배당 계산에 쓰는 규칙 값 한 벌. tb_price_rules 한 행에서 계산에 필요한 수치만 뽑은 것이다.
 * 시즌 시뮬레이터처럼 DB 없이 계산할 때는 직접 만든다.
 *
 * @param winChangePct        승리 시 변동률(%). 패배는 같은 크기로 하락
 * @param marginThresholdRuns 추가 변동이 시작되는 점수 차
 * @param marginStepPct       점수 차 1점당 추가 변동률(%p)
 * @param maxChangePct        한 경기 최대 변동률(%)
 * @param dividendPct         이긴 구단 주당 배당률(경기 전 기준가 대비 %)
 */
public record PriceRuleValues(BigDecimal winChangePct,
                              int marginThresholdRuns,
                              BigDecimal marginStepPct,
                              BigDecimal maxChangePct,
                              BigDecimal dividendPct) {

    public PriceRuleValues {
        requireNonNegative(winChangePct, "winChangePct");
        requireNonNegative(marginStepPct, "marginStepPct");
        requireNonNegative(maxChangePct, "maxChangePct");
        requireNonNegative(dividendPct, "dividendPct");
        if (marginThresholdRuns < 1) {
            throw new IllegalArgumentException("추가 변동 시작 점수 차는 1 이상이어야 합니다: " + marginThresholdRuns);
        }
    }

    /** 설정 테이블 한 행에서. */
    public static PriceRuleValues of(PriceRule rule) {
        return new PriceRuleValues(rule.getWinChangePct(), rule.getMarginThresholdRuns(), rule.getMarginStepPct(),
                rule.getMaxChangePct(), rule.getDividendPct());
    }

    private static void requireNonNegative(BigDecimal value, String name) {
        if (Objects.requireNonNull(value, name).signum() < 0) {
            throw new IllegalArgumentException(name + " 는 0 이상이어야 합니다: " + value);
        }
    }
}
