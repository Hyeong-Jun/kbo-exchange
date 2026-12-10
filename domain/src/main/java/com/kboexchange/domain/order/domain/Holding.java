package com.kboexchange.domain.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * 보유. 테이블 tb_holdings(논리 이름 holdings). 리그 멤버마다 구단별 한 행이고, 수량이 0이 되면 서비스가 행을 지운다.
 */
@Entity
@Table(name = "tb_holdings")
public class Holding {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "league_member_id", nullable = false)
    private Long leagueMemberId;

    @Column(name = "team_id", nullable = false)
    private Long teamId;

    /** 보유 수량(주). */
    @Column(name = "qty", nullable = false)
    private int qty;

    /** 평균 매수가(P). 정수로 내림(docs/api/market.md). */
    @Column(name = "avg_buy_price", nullable = false)
    private long avgBuyPrice;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** JPA 전용. */
    protected Holding() {
    }

    private Holding(Long leagueMemberId, Long teamId, Instant now) {
        this.leagueMemberId = Objects.requireNonNull(leagueMemberId, "leagueMemberId");
        this.teamId = Objects.requireNonNull(teamId, "teamId");
        this.qty = 0;
        this.avgBuyPrice = 0;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    /** 아직 한 주도 없는 빈 보유. 첫 매수 전에 만든다. */
    public static Holding empty(Long leagueMemberId, Long teamId, Instant now) {
        return new Holding(leagueMemberId, teamId, now);
    }

    /**
     * 매수. 평균 매수가 = (기존 수량 × 기존 평균 + 수량 × 가격) ÷ 전체 수량, 1P 미만 내림.
     */
    public void buy(int addQty, long price, Instant now) {
        if (addQty <= 0) {
            throw new IllegalArgumentException("매수 수량은 1 이상이어야 합니다: " + addQty);
        }
        long totalCost = (long) qty * avgBuyPrice + (long) addQty * price;
        int newQty = qty + addQty;
        this.avgBuyPrice = Math.floorDiv(totalCost, newQty);
        this.qty = newQty;
        this.updatedAt = now;
    }

    /** 매도. 평균 매수가는 그대로 둔다. 보유보다 많이 팔 수 없다(서비스가 먼저 거절한다). */
    public void sell(int subQty, Instant now) {
        if (subQty <= 0 || subQty > qty) {
            throw new IllegalArgumentException("매도 수량이 보유를 넘습니다: qty=" + qty + ", 요청=" + subQty);
        }
        this.qty -= subQty;
        this.updatedAt = now;
    }

    public boolean isEmpty() {
        return qty == 0;
    }

    public Long getId() {
        return id;
    }

    public Long getLeagueMemberId() {
        return leagueMemberId;
    }

    public Long getTeamId() {
        return teamId;
    }

    public int getQty() {
        return qty;
    }

    public long getAvgBuyPrice() {
        return avgBuyPrice;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
