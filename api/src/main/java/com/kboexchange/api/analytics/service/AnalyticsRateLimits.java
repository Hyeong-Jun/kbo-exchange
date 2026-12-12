package com.kboexchange.api.analytics.service;

import com.kboexchange.analytics.global.config.AnalyticsProperties;
import org.springframework.stereotype.Component;

import java.time.Clock;

/** 수집 API 두 개의 요청 한도. 값은 app.analytics.*-requests-per-minute. */
@Component
public class AnalyticsRateLimits {

    private final RequestRateLimiter ingest;
    private final RequestRateLimiter signup;

    public AnalyticsRateLimits(AnalyticsProperties properties, Clock clock) {
        this.ingest = new RequestRateLimiter(properties.ingestRequestsPerMinute(), clock);
        this.signup = new RequestRateLimiter(properties.signupRequestsPerMinute(), clock);
    }

    /** POST /api/events: 로그인 사용자당. */
    public boolean allowIngest(long userId) {
        return ingest.tryAcquire("u:" + userId);
    }

    /** POST /api/events/signup: IP 당. IP 는 메모리에서만 쓰고 저장하지 않는다. */
    public boolean allowSignup(String ip) {
        return signup.tryAcquire("ip:" + ip);
    }

    /** 테스트용. */
    public void clear() {
        ingest.clear();
        signup.clear();
    }
}
