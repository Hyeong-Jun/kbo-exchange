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

/** 필수 약관 동의 기록 한 건. 동의한 약관 버전과 시각을 남긴다(USR-01 ②). */
@Entity
@Table(name = "tb_user_agreements")
public class UserAgreement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "agreement_type", nullable = false, length = 20)
    private AgreementType type;

    @Column(name = "version", nullable = false, length = 20)
    private String version;

    @Column(name = "agreed_at", nullable = false)
    private Instant agreedAt;

    /** JPA 전용. */
    protected UserAgreement() {
    }

    public UserAgreement(Long userId, AgreementType type, String version, Instant agreedAt) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.type = Objects.requireNonNull(type, "type");
        this.version = Objects.requireNonNull(version, "version");
        this.agreedAt = Objects.requireNonNull(agreedAt, "agreedAt");
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public AgreementType getType() {
        return type;
    }

    public String getVersion() {
        return version;
    }

    public Instant getAgreedAt() {
        return agreedAt;
    }
}
