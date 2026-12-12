package com.kboexchange.api.analytics.service;

import java.time.Clock;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 1분 고정 창 요청 한도(메모리). 수집 API 의 사용자당 30번, 가입 전 이탈 API 의 IP 당 10번에 쓴다.
 * 서버가 여러 대면 서버마다 따로 센다(docs/api/analytics.md '요청 한도', 그때 다시 본다). 키는 저장하지 않는다.
 */
public class RequestRateLimiter {

    private record Window(long minute, int count) {
    }

    private final int limitPerMinute;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();

    public RequestRateLimiter(int limitPerMinute, Clock clock) {
        this.limitPerMinute = limitPerMinute;
        this.clock = clock;
    }

    /** 이번 요청을 세고, 한도 안이면 true. */
    public boolean tryAcquire(String key) {
        Instant now = clock.instant();
        long minute = now.getEpochSecond() / 60;
        Window w = windows.compute(key, (k, old) ->
                old == null || old.minute() != minute ? new Window(minute, 1) : new Window(minute, old.count() + 1));
        if (windows.size() > 10_000) {
            windows.entrySet().removeIf(e -> e.getValue().minute() != minute);
        }
        return w.count() <= limitPerMinute;
    }

    /** 테스트용. */
    public void clear() {
        windows.clear();
    }
}
