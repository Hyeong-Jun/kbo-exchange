package com.kboexchange.domain.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 가격·배당·시작 자금 규칙 한 벌. 테이블 tb_price_rules(논리 이름 price_rules)의 한 행이다.
 *
 * <p>행은 고치지 않는다. 수치를 바꾸려면 새 적용 시작일로 행을 하나 더 넣는다.
 * 정산은 경기일에 유효한 행을 골라 쓰므로 과거 정산은 그때 규칙으로 그대로 설명된다.
 */
@Entity
@Table(name = "tb_price_rules")
public class PriceRule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 적용 시작일(한국 날짜). 이 날짜의 경기부터 이 규칙을 쓴다. */
    @Column(name = "effective_from", nullable = false, unique = true)
    private LocalDate effectiveFrom;

    /** 승리 시 기준가 변동률(%). 패배는 같은 크기로 하락. */
    @Column(name = "win_change_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal winChangePct;

    /** 추가 변동이 시작되는 점수 차. */
    @Column(name = "margin_threshold_runs", nullable = false)
    private int marginThresholdRuns;

    /** 점수 차 1점당 추가 변동률(%p). */
    @Column(name = "margin_step_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal marginStepPct;

    /** 한 경기 최대 변동률(%). */
    @Column(name = "max_change_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal maxChangePct;

    /** 이긴 구단 보유자가 받는 주당 배당률(기준가 대비 %). 1P 미만은 버린다. */
    @Column(name = "dividend_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal dividendPct;

    /** 리그 참여 시 지급하는 시작 자금(P). */
    @Column(name = "initial_cash", nullable = false)
    private long initialCash;

    /** 이 규칙을 넣은 이유. */
    @Column(name = "note", length = 200)
    private String note;

    /** 행을 넣은 시각(UTC). */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** JPA 전용. */
    protected PriceRule() {
    }

    public PriceRule(LocalDate effectiveFrom,
                     BigDecimal winChangePct,
                     int marginThresholdRuns,
                     BigDecimal marginStepPct,
                     BigDecimal maxChangePct,
                     BigDecimal dividendPct,
                     long initialCash,
                     String note,
                     Instant createdAt) {
        this.effectiveFrom = Objects.requireNonNull(effectiveFrom, "effectiveFrom");
        this.winChangePct = Objects.requireNonNull(winChangePct, "winChangePct");
        this.marginThresholdRuns = marginThresholdRuns;
        this.marginStepPct = Objects.requireNonNull(marginStepPct, "marginStepPct");
        this.maxChangePct = Objects.requireNonNull(maxChangePct, "maxChangePct");
        this.dividendPct = Objects.requireNonNull(dividendPct, "dividendPct");
        this.initialCash = initialCash;
        this.note = note;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public Long getId() {
        return id;
    }

    public LocalDate getEffectiveFrom() {
        return effectiveFrom;
    }

    public BigDecimal getWinChangePct() {
        return winChangePct;
    }

    public int getMarginThresholdRuns() {
        return marginThresholdRuns;
    }

    public BigDecimal getMarginStepPct() {
        return marginStepPct;
    }

    public BigDecimal getMaxChangePct() {
        return maxChangePct;
    }

    public BigDecimal getDividendPct() {
        return dividendPct;
    }

    public long getInitialCash() {
        return initialCash;
    }

    public String getNote() {
        return note;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
