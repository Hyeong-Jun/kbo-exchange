package com.kboexchange.analytics.event.dto;

import com.kboexchange.analytics.event.domain.EventSource;

import java.time.LocalDate;
import java.util.Map;

/** tb_analytics_ingest_daily 한 행. rejected 는 이유 → 개수. */
public record IngestDailyRow(LocalDate kstDay, EventSource source, long received, Map<String, Long> rejected,
                             long late, long dropped) {
}
