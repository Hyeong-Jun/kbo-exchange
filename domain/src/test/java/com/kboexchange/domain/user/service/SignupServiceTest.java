package com.kboexchange.domain.user.service;

import com.kboexchange.domain.analytics.domain.SignupFunnelStep;
import com.kboexchange.domain.analytics.repository.SignupFunnelDailyRepository;
import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.user.domain.AgreementType;
import com.kboexchange.domain.user.domain.AnalyticsConsent;
import com.kboexchange.domain.user.domain.ConsentState;
import com.kboexchange.domain.user.domain.RequiredAgreementMissingException;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.dto.SignupCommand;
import com.kboexchange.domain.user.dto.SignupResult;
import com.kboexchange.domain.user.repository.AnalyticsConsentRepository;
import com.kboexchange.domain.user.repository.UserAgreementRepository;
import com.kboexchange.domain.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 가입은 계정, 약관 동의 3건, 사용 통계 동의를 한 트랜잭션으로 만든다(USR-01 ④).
 * 커밋 뒤 동작(퍼널 기록)을 확인해야 하므로 테스트 트랜잭션으로 감싸지 않는다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class SignupServiceTest {

    @Autowired
    private SignupService signupService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private UserAgreementRepository userAgreementRepository;
    @Autowired
    private AnalyticsConsentRepository analyticsConsentRepository;
    @Autowired
    private SignupFunnelDailyRepository funnelRepository;
    @Autowired
    private Clock clock;

    private static String newKakaoId() {
        return "test-" + UUID.randomUUID();
    }

    @Test
    @DisplayName("필수 3개에 동의하면 사용자 1행, 약관 동의 3행, 사용 통계 동의 1행이 생기고 퍼널 SIGNUP_DONE이 오른다")
    void signUpCreatesUserAgreementsAndConsentInOneTransaction() {
        String kakaoId = newKakaoId();
        Instant now = clock.instant();
        int before = funnelRepository.count(KoreaTime.dateOf(now), SignupFunnelStep.SIGNUP_DONE).orElse(0);

        SignupResult result = signupService.signUp(
                new SignupCommand(kakaoId, true, true, true, false, "2026-12-01"));

        User user = userRepository.findById(result.userId()).orElseThrow();
        assertThat(user.getKakaoId()).isEqualTo(kakaoId);
        assertThat(user.isInternal()).isFalse();
        assertThat(user.isWithdrawn()).isFalse();
        assertThat(user.getNickname()).isNull();

        assertThat(userAgreementRepository.findByUserId(user.getId()))
                .extracting(a -> a.getType())
                .containsExactlyInAnyOrder(AgreementType.AGE, AgreementType.TERMS, AgreementType.PRIVACY);
        assertThat(userAgreementRepository.findByUserId(user.getId()))
                .allSatisfy(a -> assertThat(a.getVersion()).isEqualTo("2026-12-01"));

        AnalyticsConsent consent = analyticsConsentRepository.findById(user.getId()).orElseThrow();
        assertThat(consent.getState()).isEqualTo(ConsentState.OFF);

        assertThat(funnelRepository.count(KoreaTime.dateOf(now), SignupFunnelStep.SIGNUP_DONE).orElse(0))
                .isEqualTo(before + 1);
    }

    @Test
    @DisplayName("사용 통계에 동의하면 state가 ON으로 저장된다")
    void analyticsConsentOnWhenAgreed() {
        SignupResult result = signupService.signUp(
                new SignupCommand(newKakaoId(), true, true, true, true, "2026-12-01"));

        assertThat(analyticsConsentRepository.findById(result.userId()).orElseThrow().getState())
                .isEqualTo(ConsentState.ON);
    }

    @Test
    @DisplayName("필수 동의가 하나라도 빠지면 거부하고 아무 행도 만들지 않는다")
    void signUpRejectsWhenRequiredAgreementMissing() {
        String kakaoId = newKakaoId();
        long usersBefore = userRepository.count();
        long agreementsBefore = userAgreementRepository.count();
        long consentsBefore = analyticsConsentRepository.count();

        assertThatThrownBy(() -> signupService.signUp(
                new SignupCommand(kakaoId, true, false, true, false, "2026-12-01")))
                .isInstanceOf(RequiredAgreementMissingException.class)
                .satisfies(e -> assertThat(((RequiredAgreementMissingException) e).getMissing())
                        .containsExactly(AgreementType.TERMS));

        assertThat(userRepository.existsByKakaoId(kakaoId)).isFalse();
        assertThat(userRepository.count()).isEqualTo(usersBefore);
        assertThat(userAgreementRepository.count()).isEqualTo(agreementsBefore);
        assertThat(analyticsConsentRepository.count()).isEqualTo(consentsBefore);
    }

    @Test
    @DisplayName("같은 카카오 회원번호로 두 번 가입할 수 없다")
    void signUpRejectsDuplicateKakaoId() {
        String kakaoId = newKakaoId();
        signupService.signUp(new SignupCommand(kakaoId, true, true, true, false, "2026-12-01"));

        assertThatThrownBy(() -> signupService.signUp(
                new SignupCommand(kakaoId, true, true, true, false, "2026-12-01")))
                .isInstanceOf(SignupService.AlreadySignedUpException.class);
    }
}
