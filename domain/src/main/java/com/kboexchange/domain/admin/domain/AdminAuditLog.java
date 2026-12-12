package com.kboexchange.domain.admin.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * 운영자 작업 감사 기록. 테이블 tb_admin_audit_logs. 누가 언제 무엇을 어떻게 바꿨는지 남긴다.
 * 탈퇴해도 지우지 않는다(ADM-01 운영자 접속 기록과 같은 근거).
 */
@Entity
@Table(name = "tb_admin_audit_logs")
public class AdminAuditLog {

    /** 경기 결과 수동 입력(POST /api/admin/games/{gameId}/result). */
    public static final String ACTION_GAME_RESULT_INPUT = "GAME_RESULT_INPUT";
    public static final String TARGET_GAME = "GAME";
    /** 관리자 분석 화면 접속(GET /api/admin/analytics, ADM-01). 개인정보의 안전성 확보조치 기준 제8조, 1년 이상 보관. */
    public static final String ACTION_ANALYTICS_VIEW = "ANALYTICS_VIEW";
    /** 대상이 화면이면 target_id 는 0(화면에는 ID 가 없다). 어느 화면인지는 detail 에 적는다. */
    public static final String TARGET_SCREEN = "SCREEN";
    public static final long NO_TARGET_ID = 0L;
    private static final int MAX_DETAIL_LENGTH = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "admin_user_id", nullable = false)
    private Long adminUserId;

    @Column(name = "action", nullable = false, length = 50)
    private String action;

    @Column(name = "target_type", nullable = false, length = 30)
    private String targetType;

    @Column(name = "target_id", nullable = false)
    private Long targetId;

    /** 바꾸기 전·후(JSON 문자열). */
    @Column(name = "detail", length = MAX_DETAIL_LENGTH)
    private String detail;

    @Column(name = "ip", length = 45)
    private String ip;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** JPA 전용. */
    protected AdminAuditLog() {
    }

    public AdminAuditLog(Long adminUserId, String action, String targetType, Long targetId, String detail, String ip,
                         Instant now) {
        this.adminUserId = Objects.requireNonNull(adminUserId, "adminUserId");
        this.action = Objects.requireNonNull(action, "action");
        this.targetType = Objects.requireNonNull(targetType, "targetType");
        this.targetId = Objects.requireNonNull(targetId, "targetId");
        this.detail = detail == null || detail.length() <= MAX_DETAIL_LENGTH ? detail
                : detail.substring(0, MAX_DETAIL_LENGTH);
        this.ip = ip == null || ip.length() <= 45 ? ip : ip.substring(0, 45);
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    public Long getId() {
        return id;
    }

    public Long getAdminUserId() {
        return adminUserId;
    }

    public String getAction() {
        return action;
    }

    public String getTargetType() {
        return targetType;
    }

    public Long getTargetId() {
        return targetId;
    }

    public String getDetail() {
        return detail;
    }

    public String getIp() {
        return ip;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
