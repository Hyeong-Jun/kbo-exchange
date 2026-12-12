package com.kboexchange.domain.user.domain;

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
 * 사용자. 테이블 tb_users(논리 이름 users)의 한 행.
 * 카카오에서는 회원번호만 받고, 이름·이메일·프로필은 받지 않는다(처리방침 제1조).
 */
@Entity
@Table(name = "tb_users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 카카오 회원번호. 카카오에서 받는 유일한 값. */
    @Column(name = "kakao_id", nullable = false, unique = true, length = 64)
    private String kakaoId;

    /** 직접 정한 닉네임. 입력 화면이 아직 설계에 없어 비어 있을 수 있다. */
    @Column(name = "nickname", length = 20)
    private String nickname;

    /** 내부·테스트 계정이면 분석 지표에서 뺀다. */
    @Column(name = "is_internal", nullable = false)
    private boolean internal;

    /** 역할. 운영자는 ADMIN(DB에서 직접 지정). */
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 10)
    private UserRole role;

    /** 초대한 사용자 ID. 그 사람이 탈퇴하면 비운다. */
    @Column(name = "invited_by")
    private Long invitedBy;

    /** 마지막으로 본 리그 ID(HOME-01 ①). 리그가 지워지면 DB가 비운다. */
    @Column(name = "last_league_id")
    private Long lastLeagueId;

    /** 가입 시각(UTC). */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** 탈퇴 시각(UTC). 있으면 즉시 순위에서 빠지고 다음 날 배치가 지운다. */
    @Column(name = "withdrawn_at")
    private Instant withdrawnAt;

    /** JPA 전용. */
    protected User() {
    }

    private User(String kakaoId, Instant createdAt) {
        this.kakaoId = Objects.requireNonNull(kakaoId, "kakaoId");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.internal = false;
        this.role = UserRole.USER;
    }

    /** 카카오 인증을 마치고 약관에 동의한 사람의 계정을 만든다. */
    public static User signUp(String kakaoId, Instant now) {
        return new User(kakaoId, now);
    }

    public boolean isWithdrawn() {
        return withdrawnAt != null;
    }

    /** 운영자인지. 탈퇴했으면 운영자로 보지 않는다. */
    public boolean isAdmin() {
        return role == UserRole.ADMIN && !isWithdrawn();
    }

    /**
     * 초대 코드로 리그에 들어왔을 때 초대한 사람을 남긴다. 첫 초대만 남기고, 이미 값이 있으면 바꾸지 않는다.
     * 자기 초대 코드로 자기가 들어오는 경우는 남기지 않는다.
     */
    public void rememberInvitedBy(Long inviterUserId) {
        if (this.invitedBy == null && inviterUserId != null && !inviterUserId.equals(this.id)) {
            this.invitedBy = inviterUserId;
        }
    }

    /** 마지막으로 본 리그를 바꾼다. 멤버인지는 서비스가 확인한다. */
    public void rememberLastLeague(Long leagueId) {
        this.lastLeagueId = leagueId;
    }

    /**
     * 탈퇴 표시(MY-01 ④). 즉시 순위에서 빠지고, 다음 날 배치가 행을 지운다.
     * 이미 탈퇴했으면 처음 시각을 유지한다(두 번 눌러도 삭제일이 미뤄지지 않게).
     */
    public void withdraw(Instant now) {
        if (this.withdrawnAt == null) {
            this.withdrawnAt = Objects.requireNonNull(now, "now");
        }
    }

    public Long getId() {
        return id;
    }

    public String getKakaoId() {
        return kakaoId;
    }

    public String getNickname() {
        return nickname;
    }

    public boolean isInternal() {
        return internal;
    }

    public UserRole getRole() {
        return role;
    }

    public Long getInvitedBy() {
        return invitedBy;
    }

    public Long getLastLeagueId() {
        return lastLeagueId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getWithdrawnAt() {
        return withdrawnAt;
    }
}
