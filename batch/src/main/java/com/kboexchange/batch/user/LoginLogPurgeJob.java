package com.kboexchange.batch.user;

import com.kboexchange.domain.user.service.LoginLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * 로그인 기록 보관 기간(3개월, 통신비밀보호법) 만료 삭제. 매일 04:10 한국 시간에 돈다.
 * 날짜 경계 계산은 {@link LoginLogService#purgeExpired}에 있고 여기는 시각만 넘긴다.
 */
@Component
public class LoginLogPurgeJob {

    private static final Logger log = LoggerFactory.getLogger(LoginLogPurgeJob.class);

    private final LoginLogService loginLogService;
    private final Clock clock;

    public LoginLogPurgeJob(LoginLogService loginLogService, Clock clock) {
        this.loginLogService = loginLogService;
        this.clock = clock;
    }

    @Scheduled(cron = "0 10 4 * * *", zone = "Asia/Seoul")
    public void purge() {
        int deleted = loginLogService.purgeExpired(clock.instant());
        log.info("로그인 기록 만료 삭제: {}건", deleted);
    }
}
