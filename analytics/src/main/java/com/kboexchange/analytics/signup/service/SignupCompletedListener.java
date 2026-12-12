package com.kboexchange.analytics.signup.service;

import com.kboexchange.analytics.signup.domain.SignupFunnelStep;
import com.kboexchange.analytics.signup.repository.SignupFunnelDailyRepository;
import com.kboexchange.domain.user.domain.SignupCompleted;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 가입이 커밋된 뒤 퍼널 SIGNUP_DONE 을 1 올린다. 가입(domain)은 analytics 를 모르고 이벤트만 낸다.
 * 롤백되면 부르지 않는다. 트랜잭션 밖에서 낸 이벤트도 받는다(fallbackExecution). 실패는 삼킨다.
 */
@Component
public class SignupCompletedListener {

    private final SignupFunnelRecorder recorder;

    public SignupCompletedListener(SignupFunnelRecorder recorder) {
        this.recorder = recorder;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSignupCompleted(SignupCompleted event) {
        recorder.recordNow(SignupFunnelStep.SIGNUP_DONE, SignupFunnelDailyRepository.NO_REASON, event.at());
    }
}
