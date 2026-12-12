package com.kboexchange.batch.analytics;

import com.kboexchange.analytics.summary.service.DailyActivitySummaryService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * 일간 요약(docs/api/analytics.md '배치' 04:30). 어제·그제·사흘 전을 날짜마다 지우고 다시 만든다.
 * tb_job_runs 잠금(30분)으로 서버가 여러 대여도 한 번만 돈다. 05:00 까지 끝나지 않으면 관리자 화면에 '주의'가 뜬다.
 */
@Component
public class DailyActivitySummaryJob {

    private final DailyActivitySummaryService summaryService;
    private final Clock clock;

    public DailyActivitySummaryJob(DailyActivitySummaryService summaryService, Clock clock) {
        this.summaryService = summaryService;
        this.clock = clock;
    }

    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    public void summarize() {
        summaryService.run(clock.instant());
    }
}
