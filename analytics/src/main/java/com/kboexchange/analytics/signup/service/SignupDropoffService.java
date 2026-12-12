package com.kboexchange.analytics.signup.service;

import com.kboexchange.analytics.signup.domain.SignupFailReason;
import com.kboexchange.analytics.signup.domain.SignupFunnelStep;
import com.kboexchange.analytics.signup.repository.SignupFunnelDailyRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;

/**
 * 가입 전 이탈 개수(POST /api/events/signup, docs/api/analytics.md '가입 전 이탈 개수').
 * 날짜별로 1을 더할 뿐이고 아무 식별자도 남기지 않는다. 저장이 실패해도 호출자는 모른다(204).
 */
@Service
public class SignupDropoffService {

    private final SignupFunnelRecorder recorder;
    private final Clock clock;

    public SignupDropoffService(SignupFunnelRecorder recorder, Clock clock) {
        this.recorder = recorder;
        this.clock = clock;
    }

    /** 브라우저가 보내는 단계. */
    public enum Step {
        START, FAIL;

        /** start, fail 만. 그 밖이면 null. */
        public static Step fromCode(String code) {
            if ("start".equals(code)) {
                return START;
            }
            if ("fail".equals(code)) {
                return FAIL;
            }
            return null;
        }
    }

    public void count(Step step, String reason) {
        switch (step) {
            case START -> recorder.recordNow(SignupFunnelStep.SIGNUP_START, SignupFunnelDailyRepository.NO_REASON,
                    clock.instant());
            case FAIL -> recorder.recordNow(SignupFunnelStep.SIGNUP_FAIL, SignupFailReason.fromCode(reason).code(),
                    clock.instant());
        }
    }
}
