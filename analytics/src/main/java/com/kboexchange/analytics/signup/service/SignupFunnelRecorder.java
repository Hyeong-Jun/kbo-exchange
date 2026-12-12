package com.kboexchange.analytics.signup.service;

import com.kboexchange.analytics.signup.domain.SignupFunnelStep;
import com.kboexchange.analytics.signup.repository.SignupFunnelDailyRepository;
import com.kboexchange.domain.global.KoreaTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;

/**
 * 가입 퍼널 개수를 올린다. 분석 기록이라 실패해도 가입·로그인은 성공해야 한다.
 *
 * <p>업무 트랜잭션 안에서 불리면 커밋 뒤에 쓰고, 밖에서 불리면 바로 쓴다. 예외는 모두 삼키고 로그만 남긴다.
 */
@Service
public class SignupFunnelRecorder {

    private static final Logger log = LoggerFactory.getLogger(SignupFunnelRecorder.class);

    private final SignupFunnelDailyRepository repository;

    public SignupFunnelRecorder(SignupFunnelDailyRepository repository) {
        this.repository = repository;
    }

    /** 지금 시각이 속한 한국 날짜의 단계 개수를 1 올린다. */
    public void record(SignupFunnelStep step, Instant now) {
        record(step, SignupFunnelDailyRepository.NO_REASON, now);
    }

    public void record(SignupFunnelStep step, String reason, Instant now) {
        if (TransactionSynchronizationManager.isSynchronizationActive()
                && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    recordNow(step, reason, now);
                }
            });
        } else {
            recordNow(step, reason, now);
        }
    }

    /** 트랜잭션과 상관없이 바로 쓴다. 커밋 뒤 리스너({@link SignupCompletedListener})가 부른다. */
    public void recordNow(SignupFunnelStep step, String reason, Instant now) {
        try {
            repository.increment(KoreaTime.dateOf(now), step, reason);
        } catch (RuntimeException e) {
            log.warn("가입 퍼널 기록 실패(step={}). 업무는 그대로 진행한다.", step, e);
        }
    }
}
