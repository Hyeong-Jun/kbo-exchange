package com.kboexchange.domain.settlement.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * 멤버별 정산 내역. 테이블 tb_member_settlements 한 행. {@link GameSettlement} 애그리거트의 일부라 그쪽에서만 만든다.
 * 한 멤버가 한 구단에 대해 이 경기로 평가액이 얼마나 바뀌었고 배당을 얼마 받았는지 남긴다.
 * 배당은 거래 기록이라 탈퇴 다음 날 지운다.
 */
@Entity
@Table(name = "tb_member_settlements")
public class MemberSettlement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "settlement_id", nullable = false)
    private GameSettlement settlement;

    @Column(name = "league_id", nullable = false)
    private Long leagueId;

    @Column(name = "league_member_id", nullable = false)
    private Long leagueMemberId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "team_id", nullable = false)
    private Long teamId;

    @Column(name = "qty", nullable = false)
    private int qty;

    @Column(name = "price_before", nullable = false)
    private long priceBefore;

    @Column(name = "price_after", nullable = false)
    private long priceAfter;

    /** 평가액 변화(P) = 수량 × (새 기준가 − 경기 전 기준가). */
    @Column(name = "price_change_amount", nullable = false)
    private long priceChangeAmount;

    @Column(name = "dividend_per_share", nullable = false)
    private long dividendPerShare;

    /** 받은 배당(P) = 수량 × 주당 배당. */
    @Column(name = "dividend_amount", nullable = false)
    private long dividendAmount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** JPA 전용. */
    protected MemberSettlement() {
    }

    MemberSettlement(GameSettlement settlement, HeldShares held, long priceBefore, long priceAfter,
                     long dividendPerShare, Instant now) {
        this.settlement = Objects.requireNonNull(settlement, "settlement");
        this.leagueId = held.leagueId();
        this.leagueMemberId = held.leagueMemberId();
        this.userId = held.userId();
        this.teamId = held.teamId();
        this.qty = held.qty();
        this.priceBefore = priceBefore;
        this.priceAfter = priceAfter;
        this.priceChangeAmount = Math.multiplyExact((long) held.qty(), priceAfter - priceBefore);
        this.dividendPerShare = dividendPerShare;
        this.dividendAmount = Math.multiplyExact((long) held.qty(), dividendPerShare);
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    public Long getId() {
        return id;
    }

    public GameSettlement getSettlement() {
        return settlement;
    }

    public Long getLeagueId() {
        return leagueId;
    }

    public Long getLeagueMemberId() {
        return leagueMemberId;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getTeamId() {
        return teamId;
    }

    public int getQty() {
        return qty;
    }

    public long getPriceBefore() {
        return priceBefore;
    }

    public long getPriceAfter() {
        return priceAfter;
    }

    public long getPriceChangeAmount() {
        return priceChangeAmount;
    }

    public long getDividendPerShare() {
        return dividendPerShare;
    }

    public long getDividendAmount() {
        return dividendAmount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
