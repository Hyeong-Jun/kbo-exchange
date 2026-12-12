package com.kboexchange.api.admin.controller;

import com.kboexchange.analytics.metric.domain.MetricRange;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView;
import com.kboexchange.analytics.metric.service.AdminAnalyticsService;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.global.exception.ApiException;
import com.kboexchange.domain.admin.service.AdminAuditService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/admin/analytics?range=4w|12w|season — 관리자 분석(ADM-01, docs/api/analytics.md '관리자 분석 API').
 * 운영자 확인은 보안 설정이 먼저 한다(아니면 403). 부를 때마다(캐시로 답해도) 접속 기록을 남긴다.
 * 특정 사용자 목록·검색·내보내기는 없다.
 */
@RestController
public class AdminAnalyticsController {

    static final String SCREEN = "ADM-01";

    private final AdminAnalyticsService analyticsService;
    private final AdminAuditService auditService;

    public AdminAnalyticsController(AdminAnalyticsService analyticsService, AdminAuditService auditService) {
        this.analyticsService = analyticsService;
        this.auditService = auditService;
    }

    @GetMapping("/api/admin/analytics")
    public AdminAnalyticsView analytics(@AuthenticationPrincipal AuthenticatedUser user,
                                        @RequestParam(required = false) String range,
                                        HttpServletRequest request) {
        MetricRange metricRange = MetricRange.fromCode(range);
        if (metricRange == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "기간은 4w, 12w, season 중 하나예요.");
        }
        auditService.recordScreenView(user.userId(), SCREEN, metricRange.code(), request.getRemoteAddr());
        return analyticsService.view(metricRange);
    }
}
