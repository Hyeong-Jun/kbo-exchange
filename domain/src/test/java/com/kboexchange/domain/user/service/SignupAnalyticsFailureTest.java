package com.kboexchange.domain.user.service;

import com.kboexchange.domain.analytics.repository.SignupFunnelDailyRepository;
import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.user.dto.SignupCommand;
import com.kboexchange.domain.user.dto.SignupResult;
import com.kboexchange.domain.user.repository.UserAgreementRepository;
import com.kboexchange.domain.user.repository.UserRepository;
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

/**
 * 분석 기록(가입 퍼널)이 실패해도 가입은 성공해야 한다(CLAUDE.md '도메인 규칙').
 * 퍼널 저장소를 예외를 던지는 가짜로 바꿔 확인한다.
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
    @DisplayName("퍼널 기록이 예외를 던져도 가입은 커밋되고 호출자에게 예외가 나지 않는다")
    void signupSucceedsEvenWhenFunnelRecordingFails() {
        Mockito.doThrow(new IllegalStateException("분석 DB 장애"))
                .when(funnelRepository).increment(any(), any());

        String kakaoId = "test-" + UUID.randomUUID();
        SignupResult result = signupService.signUp(
                new SignupCommand(kakaoId, true, true, true, false, "2026-12-01"));

        assertThat(userRepository.findById(result.userId())).isPresent();
        assertThat(userAgreementRepository.findByUserId(result.userId())).hasSize(3);
        Mockito.verify(funnelRepository).increment(any(), any());
    }
}
