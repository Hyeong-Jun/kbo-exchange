package com.kboexchange.analytics.signup.service;

import com.kboexchange.analytics.signup.domain.SignupFunnelStep;
import com.kboexchange.analytics.signup.repository.SignupFunnelDailyRepository;
import com.kboexchange.analytics.support.FlywayCleanMigrateConfig;
import com.kboexchange.analytics.support.TestData;
import com.kboexchange.domain.global.KoreaTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;

import static com.kboexchange.analytics.support.TestData.kst;
import static org.assertj.core.api.Assertions.assertThat;

/** 가입 퍼널 개수(tb_signup_funnel_daily): (날짜, 단계, 이유)마다 한 행, 트랜잭션 안이면 커밋 뒤에만 센다. */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class SignupFunnelRecorderTest {

    @Autowired
    private SignupFunnelRecorder recorder;
    @Autowired
    private SignupFunnelDailyRepository repository;
    @Autowired
    private SignupDropoffService dropoffService;
    @Autowired
    private TransactionTemplate transactionTemplate;
    @Autowired
    private TestData data;

    @BeforeEach
    void setUp() {
        data.resetAll();
    }

    @Test
    @DisplayName("같은 날짜·단계로 두 번 올리면 행은 하나, 개수는 2. 날짜는 한국 날짜로 나눈다")
    void incrementTwice() {
        LocalDate day = LocalDate.of(2031, 1, 5);
        Instant now = kst(day, 0, 30); // UTC 로는 1월 4일

        recorder.record(SignupFunnelStep.KAKAO_AUTH_OK, now);
        recorder.record(SignupFunnelStep.KAKAO_AUTH_OK, now);

        assertThat(repository.count(day, SignupFunnelStep.KAKAO_AUTH_OK)).contains(2);
        assertThat(repository.count(day.minusDays(1), SignupFunnelStep.KAKAO_AUTH_OK)).isEmpty();
        assertThat(data.count("SELECT COUNT(*) FROM tb_signup_funnel_daily")).isEqualTo(1);
    }

    @Test
    @DisplayName("트랜잭션 안에서 부르면 커밋 뒤에 세고, 롤백되면 세지 않는다")
    void afterCommitOnly() {
        LocalDate day = LocalDate.of(2031, 1, 6);
        Instant now = kst(day, 12, 0);

        transactionTemplate.executeWithoutResult(status -> {
            recorder.record(SignupFunnelStep.SIGNUP_START, now);
            assertThat(repository.count(day, SignupFunnelStep.SIGNUP_START)).isEmpty();
        });
        assertThat(repository.count(day, SignupFunnelStep.SIGNUP_START)).contains(1);

        transactionTemplate.executeWithoutResult(status -> {
            recorder.record(SignupFunnelStep.SIGNUP_START, now);
            status.setRollbackOnly();
        });
        assertThat(repository.count(day, SignupFunnelStep.SIGNUP_START)).contains(1);
    }

    @Test
    @DisplayName("가입 전 이탈 API: start, fail(kakao_cancel·그 밖은 other)을 오늘 날짜로 센다")
    void dropoffCounts() {
        LocalDate today = KoreaTime.dateOf(Instant.now());

        dropoffService.count(SignupDropoffService.Step.START, null);
        dropoffService.count(SignupDropoffService.Step.FAIL, "kakao_cancel");
        dropoffService.count(SignupDropoffService.Step.FAIL, "network");
        dropoffService.count(SignupDropoffService.Step.FAIL, null);

        assertThat(repository.count(today, SignupFunnelStep.SIGNUP_START)).contains(1);
        assertThat(repository.count(today, SignupFunnelStep.SIGNUP_FAIL, "kakao_cancel")).contains(1);
        assertThat(repository.count(today, SignupFunnelStep.SIGNUP_FAIL, "other")).contains(2);
        assertThat(SignupDropoffService.Step.fromCode("done")).isNull();
    }
}
