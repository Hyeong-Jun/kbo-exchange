package com.kboexchange.analytics.event.service;

import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.event.domain.RejectReason;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 수집 상태 카운터(docs/api/analytics.md '수집 API' 마지막 줄). 받은 수, 이유별 거부 수, 늦게 온 수, 버린 수를
 * (한국 날짜, 출처)마다 메모리에 세다가, 버퍼가 저장할 때 {@link #drain()}으로 꺼내 tb_analytics_ingest_daily 에 더한다.
 * 재시작하면 아직 쓰지 않은 개수는 잃는다(버퍼와 같은 보조 기록).
 */
@Component
public class IngestCounters {

    /** (날짜, 출처)의 늘어난 개수. */
    public record Delta(LocalDate kstDay, EventSource source, long received, long late, long dropped,
                        Map<RejectReason, Long> rejected) {
        public boolean isEmpty() {
            return received == 0 && late == 0 && dropped == 0 && rejected.isEmpty();
        }
    }

    private record Key(LocalDate kstDay, EventSource source) {
    }

    private static final class Counter {
        long received;
        long late;
        long dropped;
        final EnumMap<RejectReason, Long> rejected = new EnumMap<>(RejectReason.class);
    }

    private final Map<Key, Counter> counters = new HashMap<>();

    public synchronized void received(LocalDate kstDay, EventSource source, long count, long late) {
        Counter c = counter(kstDay, source);
        c.received += count;
        c.late += late;
    }

    public synchronized void rejected(LocalDate kstDay, EventSource source, RejectReason reason) {
        counter(kstDay, source).rejected.merge(reason, 1L, Long::sum);
    }

    public synchronized void dropped(LocalDate kstDay, EventSource source, long count) {
        counter(kstDay, source).dropped += count;
    }

    /** 지금까지 센 것을 꺼내고 0 으로 돌린다. */
    public synchronized List<Delta> drain() {
        List<Delta> out = new ArrayList<>();
        counters.forEach((k, c) -> out.add(new Delta(k.kstDay(), k.source(), c.received, c.late, c.dropped,
                new EnumMap<>(c.rejected))));
        counters.clear();
        return out;
    }

    /** 저장에 실패한 개수를 되돌려 다음 저장 때 다시 쓴다. */
    public synchronized void restore(Delta delta) {
        Counter c = counter(delta.kstDay(), delta.source());
        c.received += delta.received();
        c.late += delta.late();
        c.dropped += delta.dropped();
        delta.rejected().forEach((r, n) -> c.rejected.merge(r, n, Long::sum));
    }

    private Counter counter(LocalDate kstDay, EventSource source) {
        return counters.computeIfAbsent(new Key(kstDay, source), k -> new Counter());
    }
}
