package com.kboexchange.domain.league.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * 리그 초대. 테이블 tb_league_invites의 한 행. 멤버가 '친구 초대'를 누를 때마다 하나 생긴다.
 * 코드는 만료되지 않고, 들어온 사람의 league_members.invite_id 가 이 행을 가리킨다.
 */
@Entity
@Table(name = "tb_league_invites")
public class LeagueInvite {

    public static final int CODE_LENGTH = 8;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "league_id", nullable = false)
    private Long leagueId;

    /** 초대한 사용자 ID. */
    @Column(name = "inviter_user_id", nullable = false)
    private Long inviterUserId;

    /** 초대 코드. 대문자·숫자 8자(0 O 1 I 제외). */
    @Column(name = "code", nullable = false, unique = true, length = CODE_LENGTH)
    private String code;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** JPA 전용. */
    protected LeagueInvite() {
    }

    public LeagueInvite(Long leagueId, Long inviterUserId, String code, Instant createdAt) {
        this.leagueId = Objects.requireNonNull(leagueId, "leagueId");
        this.inviterUserId = Objects.requireNonNull(inviterUserId, "inviterUserId");
        this.code = Objects.requireNonNull(code, "code");
        if (code.length() != CODE_LENGTH) {
            throw new IllegalArgumentException("초대 코드는 " + CODE_LENGTH + "자여야 합니다: " + code);
        }
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public Long getId() {
        return id;
    }

    public Long getLeagueId() {
        return leagueId;
    }

    public Long getInviterUserId() {
        return inviterUserId;
    }

    public String getCode() {
        return code;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
