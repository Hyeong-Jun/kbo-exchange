package com.kboexchange.domain.league.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * 리그 멤버. 테이블 tb_league_members(논리 이름 league_members)의 한 행.
 * 자금은 리그마다 따로여서 현금도 여기 있다. (league_id, user_id)는 유일하다.
 */
@Entity
@Table(name = "tb_league_members")
public class LeagueMember {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "league_id", nullable = false)
    private Long leagueId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 10)
    private LeagueRole role;

    /** 들어올 때 쓴 초대 ID. 리그장은 NULL. 분석에서 초대 효과를 볼 때 쓴다. */
    @Column(name = "invite_id")
    private Long inviteId;

    /** 들어올 때 받은 자금(P). 그날 유효한 price_rules.initial_cash. 시즌 수익률의 분모. */
    @Column(name = "initial_cash", nullable = false)
    private long initialCash;

    /** 현재 현금(P). 4단계 주문이 바꾼다. */
    @Column(name = "cash", nullable = false)
    private long cash;

    /** 들어온 시각(UTC). */
    @Column(name = "joined_at", nullable = false)
    private Instant joinedAt;

    /** JPA 전용. */
    protected LeagueMember() {
    }

    private LeagueMember(Long leagueId, Long userId, LeagueRole role, Long inviteId, long initialCash, Instant joinedAt) {
        this.leagueId = Objects.requireNonNull(leagueId, "leagueId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.role = Objects.requireNonNull(role, "role");
        this.inviteId = inviteId;
        if (initialCash < 0) {
            throw new IllegalArgumentException("시작 자금은 0 이상이어야 합니다: " + initialCash);
        }
        this.initialCash = initialCash;
        this.cash = initialCash;
        this.joinedAt = Objects.requireNonNull(joinedAt, "joinedAt");
    }

    /** 리그를 만든 사람. 초대 없이 들어오며 리그장이 된다. */
    public static LeagueMember owner(Long leagueId, Long userId, long initialCash, Instant now) {
        return new LeagueMember(leagueId, userId, LeagueRole.OWNER, null, initialCash, now);
    }

    /** 초대 코드로 들어온 사람. */
    public static LeagueMember invited(Long leagueId, Long userId, Long inviteId, long initialCash, Instant now) {
        return new LeagueMember(leagueId, userId, LeagueRole.MEMBER, Objects.requireNonNull(inviteId, "inviteId"),
                initialCash, now);
    }

    /** 매수 대금을 뺀다. 잔액이 모자라면 예외(서비스가 먼저 거절하므로 보통 닿지 않는다). */
    public void withdraw(long amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("금액은 0 이상이어야 합니다: " + amount);
        }
        if (cash < amount) {
            throw new IllegalStateException("현금이 모자랍니다: cash=" + cash + ", 요청=" + amount);
        }
        this.cash -= amount;
    }

    /** 리그장 역할을 바꾼다. 리그장이 탈퇴할 때 넘겨받는 사람은 OWNER 로, 떠나는 사람은 MEMBER 로. */
    public void changeRole(LeagueRole newRole) {
        this.role = Objects.requireNonNull(newRole, "newRole");
    }

    /** 매도 대금(또는 배당)을 넣는다. */
    public void deposit(long amount) {
        if (amount < 0) {
            throw new IllegalArgumentException("금액은 0 이상이어야 합니다: " + amount);
        }
        this.cash += amount;
    }

    public Long getId() {
        return id;
    }

    public Long getLeagueId() {
        return leagueId;
    }

    public Long getUserId() {
        return userId;
    }

    public LeagueRole getRole() {
        return role;
    }

    public Long getInviteId() {
        return inviteId;
    }

    public long getInitialCash() {
        return initialCash;
    }

    public long getCash() {
        return cash;
    }

    public Instant getJoinedAt() {
        return joinedAt;
    }
}
