package com.kboexchange.domain.ops.domain;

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
 * 운영자 알림 한 건. 테이블 tb_ops_alerts. dedup_key 유일 제약이 '같은 알림은 1번만'을 지킨다
 * (예: SETTLEMENT_DELAYED:123 은 경기마다, SEASON_OPENING_MISSING:2027 은 시즌마다).
 * 보내기에 실패하면 sent_at 을 비워 두고 다음 확인에서 다시 보낸다(최대 {@link #MAX_ATTEMPTS}번).
 */
@Entity
@Table(name = "tb_ops_alerts")
public class OpsAlert {

    public static final int MAX_ATTEMPTS = 3;
    private static final int MAX_ERROR_LENGTH = 300;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "alert_type", nullable = false, length = 30)
    private OpsAlertType alertType;

    /** 중복 방지 키. {@link #dedupKey}로 만든다. */
    @Column(name = "dedup_key", nullable = false, length = 100)
    private String dedupKey;

    @Column(name = "game_id")
    private Long gameId;

    /** 보낼 문구. 개인정보를 넣지 않는다. */
    @Column(name = "message", nullable = false, length = 500)
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", length = 10)
    private AlertChannel channel;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** JPA 전용. */
    protected OpsAlert() {
    }

    private OpsAlert(OpsAlertType alertType, String subject, Long gameId, String message, Instant now) {
        this.alertType = Objects.requireNonNull(alertType, "alertType");
        this.dedupKey = dedupKey(alertType, subject);
        this.gameId = gameId;
        this.message = Objects.requireNonNull(message, "message");
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    /** 알림 종류와 대상으로 중복 방지 키를 만든다. 예: SETTLEMENT_DELAYED:123. */
    public static String dedupKey(OpsAlertType alertType, Object subject) {
        return alertType.name() + ":" + Objects.requireNonNull(subject, "subject");
    }

    /** 경기 정산 지연 알림. 경기마다 1번. */
    public static OpsAlert settlementDelayed(Long gameId, String message, Instant now) {
        Objects.requireNonNull(gameId, "gameId");
        return new OpsAlert(OpsAlertType.SETTLEMENT_DELAYED, String.valueOf(gameId), gameId, message, now);
    }

    /** 경기 미종료 알림(시작 뒤 오래 지나도 종료·취소되지 않음). 경기마다 1번. */
    public static OpsAlert gameUnfinished(Long gameId, String message, Instant now) {
        Objects.requireNonNull(gameId, "gameId");
        return new OpsAlert(OpsAlertType.GAME_UNFINISHED, String.valueOf(gameId), gameId, message, now);
    }

    /** 시즌 개막일 없음 알림. 시즌마다 1번. */
    public static OpsAlert seasonOpeningMissing(int seasonYear, String message, Instant now) {
        return new OpsAlert(OpsAlertType.SEASON_OPENING_MISSING, String.valueOf(seasonYear), null, message, now);
    }

    public void markSent(AlertChannel sentChannel, Instant now) {
        this.attempts++;
        this.channel = Objects.requireNonNull(sentChannel, "sentChannel");
        this.sentAt = Objects.requireNonNull(now, "now");
        this.lastError = null;
    }

    public void markFailed(String error) {
        this.attempts++;
        String text = error == null ? "알 수 없는 오류" : error;
        this.lastError = text.length() > MAX_ERROR_LENGTH ? text.substring(0, MAX_ERROR_LENGTH) : text;
    }

    public boolean isSent() {
        return sentAt != null;
    }

    public Long getId() {
        return id;
    }

    public OpsAlertType getAlertType() {
        return alertType;
    }

    public String getDedupKey() {
        return dedupKey;
    }

    public Long getGameId() {
        return gameId;
    }

    public String getMessage() {
        return message;
    }

    public AlertChannel getChannel() {
        return channel;
    }

    public Instant getSentAt() {
        return sentAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
