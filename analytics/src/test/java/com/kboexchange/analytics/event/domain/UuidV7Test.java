package com.kboexchange.analytics.event.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class UuidV7Test {

    @Test
    @DisplayName("버전 7·variant 2 이고, 앞 48비트가 밀리초 시각이라 시각 순으로 정렬된다")
    void versionAndTimeOrder() {
        Instant t = Instant.parse("2031-04-05T03:00:00.123Z");
        UUID id = UUID.fromString(UuidV7.next(t));

        assertThat(id.version()).isEqualTo(7);
        assertThat(id.variant()).isEqualTo(2);
        assertThat(id.getMostSignificantBits() >>> 16).isEqualTo(t.toEpochMilli());
        assertThat(UuidV7.next(t.plusMillis(1))).isGreaterThan(UuidV7.next(t));
    }

    @Test
    @DisplayName("같은 밀리초에도 겹치지 않는다")
    void unique() {
        Instant t = Instant.now();
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            ids.add(UuidV7.next(t));
        }
        assertThat(ids).hasSize(10_000);
    }
}
