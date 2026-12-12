package com.kboexchange.batch.collector;

import com.kboexchange.batch.collector.service.GameCollector;
import com.kboexchange.domain.global.KoreaTime;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

/**
 * 일정 동기화. 매일 06:00 KST 에 오늘부터 60일 일정을 받아 넣거나 고친다(docs/api/settlement.md '경기 결과 수집 포트').
 * 결과는 {@link com.kboexchange.batch.settlement.SettlementJob}이 5분마다 어제·오늘만 받는다.
 */
@Component
public class GameScheduleSyncJob {

    static final int SCHEDULE_DAYS = 60;

    private final GameCollector collector;
    private final Clock clock;

    public GameScheduleSyncJob(GameCollector collector, Clock clock) {
        this.collector = collector;
        this.clock = clock;
    }

    @Scheduled(cron = "0 0 6 * * *", zone = "Asia/Seoul")
    public void sync() {
        Instant now = clock.instant();
        LocalDate today = KoreaTime.dateOf(now);
        collector.collect(today, today.plusDays(SCHEDULE_DAYS), now);
    }
}
