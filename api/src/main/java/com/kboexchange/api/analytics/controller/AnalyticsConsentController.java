package com.kboexchange.api.analytics.controller;

import com.kboexchange.analytics.job.service.JobRunQueryService;
import com.kboexchange.api.analytics.dto.AnalyticsConsentRequest;
import com.kboexchange.api.analytics.dto.AnalyticsConsentResponse;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.domain.user.domain.AnalyticsConsent;
import com.kboexchange.domain.user.domain.ConsentState;
import com.kboexchange.domain.user.service.AnalyticsConsentService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Optional;

/**
 * 사용 통계 동의(USR-03, docs/api/analytics.md '사용 통계 동의 API'). 화면 /my/privacy 는 분석 기록을 남기지 않는다.
 * 끄면 그 순간부터 서버 기록이 멈추고, 다음 날 04:00 철회 삭제 작업이 그 사람의 분석 데이터를 지운다.
 */
@RestController
public class AnalyticsConsentController {

    private final AnalyticsConsentService consentService;
    private final JobRunQueryService jobRunQueryService;

    public AnalyticsConsentController(AnalyticsConsentService consentService, JobRunQueryService jobRunQueryService) {
        this.consentService = consentService;
        this.jobRunQueryService = jobRunQueryService;
    }

    @GetMapping("/api/me/analytics-consent")
    public AnalyticsConsentResponse get(@AuthenticationPrincipal AuthenticatedUser user) {
        return toResponse(consentService.find(user.userId()));
    }

    /** 같은 값이면 바꾸지 않는다(changedAt 그대로). */
    @PutMapping("/api/me/analytics-consent")
    public AnalyticsConsentResponse change(@AuthenticationPrincipal AuthenticatedUser user,
                                           @RequestBody @Valid AnalyticsConsentRequest body) {
        return toResponse(Optional.of(consentService.change(user.userId(), ConsentState.valueOf(body.state()))));
    }

    private AnalyticsConsentResponse toResponse(Optional<AnalyticsConsent> consent) {
        if (consent.isEmpty()) {
            return new AnalyticsConsentResponse(ConsentState.OFF.name(), null, false);
        }
        AnalyticsConsent c = consent.get();
        boolean pending = false;
        if (c.getState() == ConsentState.OFF) {
            Optional<Instant> lastPurge = jobRunQueryService.lastConsentPurgeFinishedAt();
            pending = lastPurge.isEmpty() || c.getChangedAt().isAfter(lastPurge.get());
        }
        return new AnalyticsConsentResponse(c.getState().name(), c.getChangedAt(), pending);
    }
}
