package com.kboexchange.domain.user.service;

import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.user.domain.LoginLog;
import com.kboexchange.domain.user.repository.LoginLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * 로그인 기록(접속 일시, IP). 통신비밀보호법 제15조의2에 따라 3개월 보관한 뒤 지운다.
 * 사용 통계 동의와 상관없이 남기고, 탈퇴해도 3개월은 남는다.
 */
@Service
public class LoginLogService {

    /** 보관 기간(달). 통신비밀보호법 시행령 제41조: 로그기록 3개월 이상. */
    public static final int RETENTION_MONTHS = 3;

    private final LoginLogRepository loginLogRepository;
    private final Clock clock;

    public LoginLogService(LoginLogRepository loginLogRepository, Clock clock) {
        this.loginLogRepository = loginLogRepository;
        this.clock = clock;
    }

    @Transactional
    public LoginLog record(Long userId, String ip) {
        return loginLogRepository.save(new LoginLog(userId, clock.instant(), ip));
    }

    /**
     * 기준 시각에서 3개월(한국 시간 기준) 이전 기록을 지운다. batch가 매일 부른다.
     *
     * @param now 기준 시각. 테스트에서 경계를 확인할 수 있게 인자로 받는다
     * @return 지운 행 수
     */
    @Transactional
    public int purgeExpired(Instant now) {
        Instant cutoff = KoreaTime.minusMonths(now, RETENTION_MONTHS);
        return loginLogRepository.deleteByLoggedInAtBefore(cutoff);
    }
}
