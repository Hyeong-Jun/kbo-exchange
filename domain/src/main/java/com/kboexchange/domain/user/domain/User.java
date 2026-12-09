package com.kboexchange.domain.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

    /** 초대한 사용자 ID. 그 사람이 탈퇴하면 비운다. */
    @Column(name = "invited_by")
    private Long invitedBy;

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
    }

    /** 카카오 인증을 마치고 약관에 동의한 사람의 계정을 만든다. */
    public static User signUp(String kakaoId, Instant now) {
        return new User(kakaoId, now);
    }

    public boolean isWithdrawn() {
        return withdrawnAt != null;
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

    public Long getInvitedBy() {
        return invitedBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getWithdrawnAt() {
        return withdrawnAt;
    }
}
