package com.kboexchange.domain.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * 사용 통계(선택) 동의 상태. 사용자 1명이 1행(docs/analytics-design.md의 analytics_consent).
 * OFF면 브라우저 트래커도 서버 @TrackUsage도 이 사용자를 건너뛴다.
 */
@Entity
@Table(name = "tb_analytics_consent")
public class AnalyticsConsent {

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 3)
    private ConsentState state;

    /** 마지막으로 바뀐 시각(UTC). 철회하면 이 시각 이전 기록을 다음 날 지운다. */
    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    /** JPA 전용. */
    protected AnalyticsConsent() {
    }

    public AnalyticsConsent(Long userId, ConsentState state, Instant changedAt) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.state = Objects.requireNonNull(state, "state");
        this.changedAt = Objects.requireNonNull(changedAt, "changedAt");
    }

    /**
     * 상태를 바꾼다. 같은 값이면 바꾸지 않고 false(changedAt 그대로, docs/api/analytics.md '사용 통계 동의 API').
     */
    public boolean change(ConsentState newState, Instant now) {
        Objects.requireNonNull(newState, "newState");
        if (this.state == newState) {
            return false;
        }
        this.state = newState;
        this.changedAt = Objects.requireNonNull(now, "now");
        return true;
    }

    public boolean isOn() {
        return state == ConsentState.ON;
    }

    public Long getUserId() {
        return userId;
    }

    public ConsentState getState() {
        return state;
    }

    public Instant getChangedAt() {
        return changedAt;
    }
}
