package com.kboexchange.batch.user;

import com.kboexchange.analytics.purge.service.AnalyticsPurgeService;
import com.kboexchange.domain.user.service.WithdrawnUserPurgeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;

/**
 * 탈퇴 다음 날 삭제(docs/screens.md MY-01 ④). 매일 03:30 한국 시간에 돈다.
 * 어제까지 탈퇴한 사람의 분석 데이터(원본·식별자 연결·일간 요약·구단 조회 기록, docs/api/analytics.md '배치')를 먼저 지우고,
 * 거래 기록·동의 기록·사용자 행을 지운다. 로그인 기록은 {@link LoginLogPurgeJob}(04:10)이 따로 3개월 뒤 지운다.
 * 날짜 경계와 삭제 순서는 {@link WithdrawnUserPurgeService}에 있고 여기는 시각만 넘긴다.
 */
@Component
public class WithdrawnUserPurgeJob {

    private static final Logger log = LoggerFactory.getLogger(WithdrawnUserPurgeJob.class);

    private final AnalyticsPurgeService analyticsPurgeService;
    private final WithdrawnUserPurgeService purgeService;
    private final Clock clock;

    public WithdrawnUserPurgeJob(AnalyticsPurgeService analyticsPurgeService,
                                 WithdrawnUserPurgeService purgeService,
                                 Clock clock) {
        this.analyticsPurgeService = analyticsPurgeService;
        this.purgeService = purgeService;
        this.clock = clock;
    }

    @Scheduled(cron = "0 30 3 * * *", zone = "Asia/Seoul")
    public void purge() {
        Instant now = clock.instant();
        // 분석 데이터는 user_id 에 FK 가 없어 계정 삭제와 함께 지워지지 않는다. 먼저 지운다(계정이 없는 고아 행도 함께).
        int analyticsUsers = analyticsPurgeService.purgeWithdrawn(now);
        log.info("탈퇴 사용자 분석 데이터 삭제: {}명", analyticsUsers);
        WithdrawnUserPurgeService.Result result = purgeService.purgeExpired(now);
        log.info("탈퇴 사용자 삭제: {}명 지움, {}명 건너뜀", result.purged(), result.skipped());
    }
}
