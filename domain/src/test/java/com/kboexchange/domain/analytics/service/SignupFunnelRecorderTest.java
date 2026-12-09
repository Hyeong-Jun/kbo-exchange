package com.kboexchange.domain.analytics.service;

import com.kboexchange.domain.analytics.domain.SignupFunnelStep;
import com.kboexchange.domain.analytics.repository.SignupFunnelDailyRepository;
import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/** 가입 퍼널은 (날짜, 단계)마다 한 행이고 같은 키로 다시 올리면 cnt만 1 커진다. */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class SignupFunnelRecorderTest {

    @Autowired
    private SignupFunnelRecorder recorder;
    @Autowired
    private SignupFunnelDailyRepository repository;
    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @DisplayName("같은 날짜·단계로 두 번 올리면 행은 하나, cnt는 2다")
    void incrementTwiceOnSameKeyAddsUpToTwo() {
        LocalDate day = LocalDate.of(2031, 1, 5);
        // 2031-01-05 00:30 KST = 2031-01-04 15:30 UTC. 한국 날짜로 나뉘는지도 함께 본다.
        Instant now = day.atTime(0, 30).atOffset(ZoneOffset.ofHours(9)).toInstant();

        recorder.record(SignupFunnelStep.KAKAO_AUTH_OK, now);
        recorder.record(SignupFunnelStep.KAKAO_AUTH_OK, now);

        assertThat(repository.count(day, SignupFunnelStep.KAKAO_AUTH_OK)).contains(2);
        assertThat(repository.count(day.minusDays(1), SignupFunnelStep.KAKAO_AUTH_OK)).isEmpty();
    }

    @Test
    @DisplayName("업무 트랜잭션 안에서 부르면 커밋 뒤에 올라가고, 롤백되면 올라가지 않는다")
    void recordsAfterCommitOnly() {
        LocalDate day = LocalDate.of(2031, 2, 10);
        Instant now = day.atTime(12, 0).atOffset(ZoneOffset.ofHours(9)).toInstant();

        transactionTemplate.executeWithoutResult(status -> {
            recorder.record(SignupFunnelStep.SIGNUP_DONE, now);
            assertThat(repository.count(day, SignupFunnelStep.SIGNUP_DONE)).isEmpty();
        });
        assertThat(repository.count(day, SignupFunnelStep.SIGNUP_DONE)).contains(1);

        transactionTemplate.executeWithoutResult(status -> {
            recorder.record(SignupFunnelStep.SIGNUP_DONE, now);
            status.setRollbackOnly();
        });
        assertThat(repository.count(day, SignupFunnelStep.SIGNUP_DONE)).contains(1);
    }
}
