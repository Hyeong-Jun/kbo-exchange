package com.kboexchange.batch.analytics;

import com.kboexchange.analytics.purge.service.AnalyticsPurgeService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 사용 통계 철회자 삭제(docs/api/analytics.md '배치' 04:00, USR-03). 지금 OFF 인 사람의 원본·식별자 연결·일간 요약·
 * 구단 조회 기록을 지우고, 다시 켠 사람은 다시 켜기 전 기록을 지운다. 끝나면 tb_job_runs 에 완료 시각이 남는다
 * (동의 화면의 '삭제 대기' 표시가 이 시각으로 꺼진다).
 */
@Component
public class AnalyticsConsentPurgeJob {

    private final AnalyticsPurgeService purgeService;

    public AnalyticsConsentPurgeJob(AnalyticsPurgeService purgeService) {
        this.purgeService = purgeService;
    }

    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    public void purge() {
        purgeService.purgeRevoked();
    }
}
