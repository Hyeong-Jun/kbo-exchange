package com.kboexchange.api.analytics.controller;

import com.kboexchange.analytics.event.dto.IngestResult;
import com.kboexchange.analytics.event.service.EventIngestService;
import com.kboexchange.analytics.event.service.InvalidEventBatchException;
import com.kboexchange.analytics.signup.service.SignupDropoffService;
import com.kboexchange.api.analytics.dto.SignupDropoffRequest;
import com.kboexchange.api.analytics.service.AnalyticsRateLimits;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.global.exception.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;

/**
 * 브라우저 이벤트 수집(docs/api/analytics.md '수집 API', '가입 전 이탈 개수').
 *
 * <ul>
 *   <li>POST /api/events: 로그인 필수, CSRF 필요. 사용자당 1분 30번(넘으면 429)</li>
 *   <li>POST /api/events/signup: 로그인 없이, CSRF 필요. IP 당 1분 10번(넘으면 204 로 받고 세지 않는다)</li>
 * </ul>
 */
@RestController
public class EventController {

    private final EventIngestService ingestService;
    private final SignupDropoffService signupDropoffService;
    private final AnalyticsRateLimits rateLimits;
    private final Clock clock;

    public EventController(EventIngestService ingestService,
                           SignupDropoffService signupDropoffService,
                           AnalyticsRateLimits rateLimits,
                           Clock clock) {
        this.ingestService = ingestService;
        this.signupDropoffService = signupDropoffService;
        this.rateLimits = rateLimits;
        this.clock = clock;
    }

    /** 본문은 바이트로 받아 크기(64KB)와 JSON 여부를 직접 본다. 사용자는 세션으로 정하고 본문의 user_id 는 읽지 않는다. */
    @PostMapping("/api/events")
    public IngestResult ingest(@AuthenticationPrincipal AuthenticatedUser user,
                               @RequestBody(required = false) byte[] body) {
        if (!rateLimits.allowIngest(user.userId())) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS", "요청이 너무 많아요. 잠시 뒤에 다시 보내 주세요.");
        }
        try {
            return ingestService.ingest(user.userId(), body, clock.instant());
        } catch (InvalidEventBatchException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_BATCH", "이벤트 묶음이 올바르지 않아요.");
        }
    }

    /** 날짜별 개수만 1 올린다. 식별자는 남기지 않는다. 한도를 넘거나 저장이 실패해도 204. */
    @PostMapping("/api/events/signup")
    public ResponseEntity<Void> signupDropoff(@RequestBody SignupDropoffRequest body, HttpServletRequest request) {
        SignupDropoffService.Step step = SignupDropoffService.Step.fromCode(body.step());
        if (step == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "요청 내용이 올바르지 않아요.");
        }
        if (rateLimits.allowSignup(request.getRemoteAddr())) {
            signupDropoffService.count(step, body.reason());
        }
        return ResponseEntity.noContent().build();
    }
}
