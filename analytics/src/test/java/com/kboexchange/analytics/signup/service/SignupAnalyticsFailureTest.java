package com.kboexchange.analytics.signup.service;

import com.kboexchange.analytics.signup.domain.SignupFunnelStep;
import com.kboexchange.analytics.signup.repository.SignupFunnelDailyRepository;
import com.kboexchange.analytics.support.FlywayCleanMigrateConfig;
import com.kboexchange.domain.user.dto.SignupCommand;
import com.kboexchange.domain.user.dto.SignupResult;
import com.kboexchange.domain.user.repository.UserAgreementRepository;
import com.kboexchange.domain.user.repository.UserRepository;
import com.kboexchange.domain.user.service.SignupService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

/**
 * 분석 기록(가입 퍼널)이 실패해도 가입은 성공해야 한다(CLAUDE.md '도메인 규칙').
 * domain 의 SignupService 는 SignupCompleted 이벤트만 내고, analytics 가 커밋 뒤에 받아 센다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class SignupAnalyticsFailureTest {

    @Autowired
    private SignupService signupService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private UserAgreementRepository userAgreementRepository;

    @MockitoBean
    private SignupFunnelDailyRepository funnelRepository;

    @Test
    @DisplayName("퍼널 저장이 예외를 던져도 가입은 커밋되고 호출자에게 예외가 나지 않는다")
    void signupSucceedsEvenWhenFunnelRecordingFails() {
        Mockito.doThrow(new IllegalStateException("분석 DB 장애"))
                .when(funnelRepository).increment(any(), any(), any());

        SignupResult result = signupService.signUp(
                new SignupCommand("test-" + UUID.randomUUID(), "테스트회원", true, true, true, false, "2026-12-01"));

        assertThat(userRepository.findById(result.userId())).isPresent();
        assertThat(userAgreementRepository.findByUserId(result.userId())).hasSize(3);
        Mockito.verify(funnelRepository).increment(any(), eq(SignupFunnelStep.SIGNUP_DONE), any());
    }
}
