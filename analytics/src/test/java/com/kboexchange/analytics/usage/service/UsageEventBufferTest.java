package com.kboexchange.analytics.usage.service;

import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.event.domain.UuidV7;
import com.kboexchange.analytics.event.dto.RawEvent;
import com.kboexchange.analytics.event.repository.EventRawRepository;
import com.kboexchange.analytics.event.repository.IngestDailyRepository;
import com.kboexchange.analytics.event.service.IngestCounters;
import com.kboexchange.analytics.global.config.AnalyticsProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** 메모리 버퍼: 가득 차면 버리고 dropped 로 세며, 저장이 실패해도 요청 쪽으로 예외가 나가지 않는다. */
class UsageEventBufferTest {

    /** 2031-04-05 12:00 KST */
    private static final Instant NOW = Instant.parse("2031-04-05T03:00:00Z");
    private static final LocalDate DAY = LocalDate.of(2031, 4, 5);

    private EventRawRepository rawRepository;
    private IngestDailyRepository ingestRepository;
    private UsageEventBuffer buffer;

    @BeforeEach
    void setUp() {
        rawRepository = mock(EventRawRepository.class);
        ingestRepository = mock(IngestDailyRepository.class);
        AnalyticsProperties properties = new AnalyticsProperties(2, Duration.ofSeconds(1), false, Duration.ofSeconds(10),
                50, 65536, Duration.ofDays(3), 30, 10, Duration.ofMinutes(5), Duration.ofDays(90), 1, 1000,
                Duration.ofMinutes(30));
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        buffer = new UsageEventBuffer(rawRepository, ingestRepository, new IngestCounters(),
                new UsageDeduplicator(properties), properties, clock);
    }

    private static RawEvent event() {
        return new RawEvent(UuidV7.next(NOW), "team_view", EventSource.SERVER, 1L, null, null,
                "{\"team_code\":\"LG\"}", null, NOW, NOW, false, null, null);
    }

    @Test
    @DisplayName("큐가 가득 차면 버리고 dropped 로 센다")
    void dropsWhenFull() {
        buffer.offer(event());
        buffer.offer(event());
        buffer.offer(event());
        assertThat(buffer.size()).isEqualTo(2);

        buffer.flushNow();

        verify(rawRepository).insertAll(Mockito.argThat(list -> list.size() == 2));
        verify(ingestRepository).add(eq(DAY), eq(EventSource.SERVER), eq(2L), eq(0L), eq(1L), anyMap());
    }

    @Test
    @DisplayName("원본 저장이 실패하면 그 묶음을 dropped 로 세고 예외를 밖으로 내지 않는다")
    void countsDroppedOnDbFailure() {
        doThrow(new IllegalStateException("분석 DB 장애")).when(rawRepository).insertAll(anyList());
        buffer.offer(event());
        buffer.offer(event());

        buffer.flushNow();

        verify(ingestRepository).add(eq(DAY), eq(EventSource.SERVER), eq(0L), eq(0L), eq(2L), anyMap());
        assertThat(buffer.size()).isZero();
    }

    @Test
    @DisplayName("수집 상태 저장이 실패하면 카운터를 되돌려 다음 저장 때 다시 쓴다")
    void restoresCountersWhenIngestWriteFails() {
        doThrow(new IllegalStateException("분석 DB 장애")).doNothing()
                .when(ingestRepository).add(any(), any(), anyLong(), anyLong(), anyLong(), anyMap());
        buffer.offer(event());

        buffer.flushNow();
        buffer.flushNow();

        verify(ingestRepository, times(2)).add(eq(DAY), eq(EventSource.SERVER), eq(1L), eq(0L), eq(0L), eq(Map.of()));
    }

    @Test
    @DisplayName("빈 큐는 저장하지 않는다")
    void emptyFlush() {
        buffer.flushNow();

        verify(rawRepository, never()).insertAll(anyList());
        verify(ingestRepository, never()).add(any(), any(), anyLong(), anyLong(), anyLong(), anyMap());
    }
}
