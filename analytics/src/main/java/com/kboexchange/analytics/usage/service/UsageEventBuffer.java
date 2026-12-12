package com.kboexchange.analytics.usage.service;

import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.event.dto.RawEvent;
import com.kboexchange.analytics.event.repository.EventRawRepository;
import com.kboexchange.analytics.event.repository.IngestDailyRepository;
import com.kboexchange.analytics.event.service.IngestCounters;
import com.kboexchange.analytics.global.config.AnalyticsProperties;
import com.kboexchange.domain.global.KoreaTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * 서버 사용 기록의 메모리 버퍼(docs/api/analytics.md '@TrackUsage').
 *
 * <ul>
 *   <li>크기 10,000 의 큐. 가득 차면 버리고 dropped 로 센다</li>
 *   <li>1초마다 한 스레드가 묶어 저장한다. 저장이 실패하면 그 묶음을 버리고 dropped 로 센다</li>
 *   <li>같은 때에 수집 카운터({@link IngestCounters})도 tb_analytics_ingest_daily 에 더한다</li>
 *   <li>재시작하면 남은 것은 잃는다(보조 기록이라 허용). 정상 종료 때는 한 번 더 저장하고 끝낸다</li>
 * </ul>
 * 업무 트랜잭션과 다른 스레드에서 쓰므로 분석 저장이 실패해도 조회·주문 응답에는 영향이 없다.
 */
@Component
public class UsageEventBuffer implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(UsageEventBuffer.class);

    private final BlockingQueue<RawEvent> queue;
    private final EventRawRepository eventRawRepository;
    private final IngestDailyRepository ingestDailyRepository;
    private final IngestCounters counters;
    private final UsageDeduplicator deduplicator;
    private final AnalyticsProperties properties;
    private final Clock clock;
    private final Object flushLock = new Object();
    private volatile ScheduledExecutorService executor;

    public UsageEventBuffer(EventRawRepository eventRawRepository,
                            IngestDailyRepository ingestDailyRepository,
                            IngestCounters counters,
                            UsageDeduplicator deduplicator,
                            AnalyticsProperties properties,
                            Clock clock) {
        this.queue = new ArrayBlockingQueue<>(properties.bufferCapacity());
        this.eventRawRepository = eventRawRepository;
        this.ingestDailyRepository = ingestDailyRepository;
        this.counters = counters;
        this.deduplicator = deduplicator;
        this.properties = properties;
        this.clock = clock;
    }

    /** 큐에 넣는다. 가득 차면 버리고 dropped 로 센다. 호출한 요청은 기다리지 않는다. */
    public void offer(RawEvent event) {
        if (!queue.offer(event)) {
            counters.dropped(KoreaTime.dateOf(event.receivedAt()), EventSource.SERVER, 1);
        }
    }

    /** 지금 큐와 카운터를 저장한다. 주기 스레드와 테스트가 부르고, 동시에 두 번 돌지 않는다. */
    public void flushNow() {
        synchronized (flushLock) {
            List<RawEvent> batch = new ArrayList<>();
            queue.drainTo(batch);
            if (!batch.isEmpty()) {
                Map<LocalDate, Long> perDay = batch.stream()
                        .collect(Collectors.groupingBy(e -> KoreaTime.dateOf(e.receivedAt()), TreeMap::new,
                                Collectors.counting()));
                try {
                    eventRawRepository.insertAll(batch);
                    perDay.forEach((day, n) -> counters.received(day, EventSource.SERVER, n, 0));
                } catch (RuntimeException e) {
                    log.warn("서버 사용 기록 {}개 저장 실패, 버린다: {}", batch.size(), e.getMessage());
                    perDay.forEach((day, n) -> counters.dropped(day, EventSource.SERVER, n));
                }
            }
            for (IngestCounters.Delta delta : counters.drain()) {
                if (delta.isEmpty()) {
                    continue;
                }
                try {
                    ingestDailyRepository.add(delta.kstDay(), delta.source(), delta.received(), delta.late(),
                            delta.dropped(), delta.rejected());
                } catch (RuntimeException e) {
                    log.warn("수집 상태 저장 실패, 다음에 다시 쓴다: {}", e.getMessage());
                    counters.restore(delta);
                }
            }
            deduplicator.prune(clock.instant());
        }
    }

    public int size() {
        return queue.size();
    }

    /** 테스트용: 저장하지 않고 비운다. */
    public void clear() {
        queue.clear();
    }

    @Override
    public void start() {
        if (!properties.autoFlush() || executor != null) {
            return;
        }
        ScheduledExecutorService ex = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "analytics-flush");
            t.setDaemon(true);
            return t;
        });
        long millis = properties.flushInterval().toMillis();
        ex.scheduleWithFixedDelay(this::flushQuietly, millis, millis, TimeUnit.MILLISECONDS);
        executor = ex;
    }

    private void flushQuietly() {
        try {
            flushNow();
        } catch (RuntimeException e) {
            log.warn("분석 버퍼 저장 중 오류: {}", e.getMessage());
        }
    }

    @Override
    public void stop() {
        ScheduledExecutorService ex = executor;
        executor = null;
        if (ex != null) {
            ex.shutdown();
            try {
                ex.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        flushQuietly();
    }

    @Override
    public boolean isRunning() {
        return executor != null;
    }

    /** DataSource 보다 먼저 멈추도록 늦게 시작하고 일찍 멈춘다. */
    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 100;
    }
}
