package com.kboexchange.batch.analytics;

import com.kboexchange.analytics.purge.service.AnalyticsPurgeService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * 분석 보관 기간 삭제(docs/api/analytics.md '배치' 04:50). tb_event_raw 는 받은 지 90일 지난 행을 1,000개씩,
 * 가입 전 이탈·수집 상태 개수는 1년 지난 행을 지운다.
 */
@Component
public class AnalyticsRetentionJob {

    private final AnalyticsPurgeService purgeService;
    private final Clock clock;

    public AnalyticsRetentionJob(AnalyticsPurgeService purgeService, Clock clock) {
        this.purgeService = purgeService;
        this.clock = clock;
    }

    @Scheduled(cron = "0 50 4 * * *", zone = "Asia/Seoul")
    public void purge() {
        purgeService.purgeExpired(clock.instant());
    }
}
