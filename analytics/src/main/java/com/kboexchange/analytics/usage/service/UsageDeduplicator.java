package com.kboexchange.analytics.usage.service;

import com.kboexchange.analytics.global.config.AnalyticsProperties;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 같은 사용자의 같은 이벤트(이름 + 속성)가 10초 안에 다시 오면 한 번으로 센다. 새로고침으로 숫자가 부풀지 않게 한다.
 * 메모리 표라 서버마다 따로 센다(서버가 여러 대면 그때 다시 본다).
 */
@Component
public class UsageDeduplicator {

    private final ConcurrentHashMap<String, Instant> lastSeen = new ConcurrentHashMap<>();
    private final AnalyticsProperties properties;

    public UsageDeduplicator(AnalyticsProperties properties) {
        this.properties = properties;
    }

    /** 처음이거나 창이 지났으면 true(기록한다). 창 안에 다시 왔으면 false. */
    public boolean firstWithinWindow(String key, Instant now) {
        boolean[] first = {false};
        lastSeen.compute(key, (k, previous) -> {
            if (previous == null || !now.isBefore(previous.plus(properties.dedupWindow()))) {
                first[0] = true;
                return now;
            }
            return previous;
        });
        return first[0];
    }

    /** 창이 지난 항목을 지운다. 버퍼가 저장할 때 부른다. */
    public void prune(Instant now) {
        Instant cutoff = now.minus(properties.dedupWindow());
        lastSeen.entrySet().removeIf(e -> e.getValue().isBefore(cutoff));
    }

    public void clear() {
        lastSeen.clear();
    }
}
