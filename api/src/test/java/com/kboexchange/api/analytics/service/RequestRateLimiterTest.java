package com.kboexchange.api.analytics.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class RequestRateLimiterTest {

    /** 테스트가 시각을 옮기는 시계. */
    private static final class MovableClock extends Clock {
        private Instant now;

        MovableClock(Instant now) {
            this.now = now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    @DisplayName("1분 창에서 한도까지만 허용하고, 다음 분이 되면 다시 센다. 키마다 따로 센다")
    void fixedWindow() {
        MovableClock clock = new MovableClock(Instant.parse("2031-04-05T03:00:10Z"));
        RequestRateLimiter limiter = new RequestRateLimiter(3, clock);

        assertThat(limiter.tryAcquire("u1")).isTrue();
        assertThat(limiter.tryAcquire("u1")).isTrue();
        assertThat(limiter.tryAcquire("u1")).isTrue();
        assertThat(limiter.tryAcquire("u1")).isFalse();
        assertThat(limiter.tryAcquire("u2")).isTrue();

        clock.now = Instant.parse("2031-04-05T03:01:00Z");
        assertThat(limiter.tryAcquire("u1")).isTrue();
    }
}
