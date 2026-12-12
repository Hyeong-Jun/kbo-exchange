package com.kboexchange.domain.user.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.user.domain.AgreementType;
import com.kboexchange.domain.user.domain.AnalyticsConsent;
import com.kboexchange.domain.user.domain.ConsentState;
import com.kboexchange.domain.user.domain.InvalidNicknameException;
import com.kboexchange.domain.user.domain.RequiredAgreementMissingException;
import com.kboexchange.domain.user.domain.SignupCompleted;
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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 가입은 닉네임을 넣은 계정, 약관 동의 3건, 사용 통계 동의를 한 트랜잭션으로 만든다(USR-01 ④·⑤).
 * 가입 퍼널 개수는 analytics 모듈이 SignupCompleted 이벤트로 올린다. 여기서는 이벤트가 나가는지만 본다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
@RecordApplicationEvents
class SignupServiceTest {

    private static final String NICKNAME = "야구광";

    @Autowired
    private SignupService signupService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private UserAgreementRepository userAgreementRepository;
    @Autowired
    private AnalyticsConsentRepository analyticsConsentRepository;
    @Autowired
    private ApplicationEvents events;
    @Autowired
    private Clock clock;

    private static String newKakaoId() {
        return "test-" + UUID.randomUUID();
    }

    @Test
    @DisplayName("필수 3개에 동의하면 사용자 1행(닉네임 포함), 약관 동의 3행, 사용 통계 동의 1행이 생기고 SignupCompleted 이벤트가 나간다")
    void signUpCreatesUserAgreementsAndConsentInOneTransaction() {
        String kakaoId = newKakaoId();
        Instant now = clock.instant();

        SignupResult result = signupService.signUp(
                new SignupCommand(kakaoId, NICKNAME, true, true, true, false, "2026-12-01"));

        User user = userRepository.findById(result.userId()).orElseThrow();
        assertThat(user.getKakaoId()).isEqualTo(kakaoId);
        assertThat(user.isInternal()).isFalse();
        assertThat(user.isWithdrawn()).isFalse();
        assertThat(user.getNickname()).isEqualTo(NICKNAME);

        assertThat(userAgreementRepository.findByUserId(user.getId()))
                .extracting(a -> a.getType())
                .containsExactlyInAnyOrder(AgreementType.AGE, AgreementType.TERMS, AgreementType.PRIVACY);
        assertThat(userAgreementRepository.findByUserId(user.getId()))
                .allSatisfy(a -> assertThat(a.getVersion()).isEqualTo("2026-12-01"));

        AnalyticsConsent consent = analyticsConsentRepository.findById(user.getId()).orElseThrow();
        assertThat(consent.getState()).isEqualTo(ConsentState.OFF);

        assertThat(events.stream(SignupCompleted.class))
                .singleElement()
                .satisfies(e -> {
                    assertThat(e.userId()).isEqualTo(user.getId());
                    assertThat(e.at()).isAfterOrEqualTo(now);
                });
    }

    @Test
    @DisplayName("닉네임은 앞뒤 공백을 잘라 저장한다")
    void signUpStoresStrippedNickname() {
        SignupResult result = signupService.signUp(
                new SignupCommand(newKakaoId(), "  Tigers7 ", true, true, true, false, "2026-12-01"));

        assertThat(userRepository.findById(result.userId()).orElseThrow().getNickname()).isEqualTo("Tigers7");
    }

    @Test
    @DisplayName("사용 통계에 동의하면 state가 ON으로 저장된다")
    void analyticsConsentOnWhenAgreed() {
        SignupResult result = signupService.signUp(
                new SignupCommand(newKakaoId(), NICKNAME, true, true, true, true, "2026-12-01"));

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
                new SignupCommand(kakaoId, NICKNAME, true, false, true, false, "2026-12-01")))
                .isInstanceOf(RequiredAgreementMissingException.class)
                .satisfies(e -> assertThat(((RequiredAgreementMissingException) e).getMissing())
                        .containsExactly(AgreementType.TERMS));

        assertThat(userRepository.existsByKakaoId(kakaoId)).isFalse();
        assertThat(userRepository.count()).isEqualTo(usersBefore);
        assertThat(userAgreementRepository.count()).isEqualTo(agreementsBefore);
        assertThat(analyticsConsentRepository.count()).isEqualTo(consentsBefore);
    }

    @Test
    @DisplayName("닉네임이 규칙에 맞지 않거나 없으면 거부하고 아무 행도 만들지 않는다")
    void signUpRejectsInvalidNickname() {
        String kakaoId = newKakaoId();
        long usersBefore = userRepository.count();
        long agreementsBefore = userAgreementRepository.count();
        long consentsBefore = analyticsConsentRepository.count();

        assertThatThrownBy(() -> signupService.signUp(
                new SignupCommand(kakaoId, "야", true, true, true, false, "2026-12-01")))
                .isInstanceOf(InvalidNicknameException.class);
        assertThatThrownBy(() -> signupService.signUp(
                new SignupCommand(kakaoId, null, true, true, true, false, "2026-12-01")))
                .isInstanceOf(InvalidNicknameException.class);

        assertThat(userRepository.existsByKakaoId(kakaoId)).isFalse();
        assertThat(userRepository.count()).isEqualTo(usersBefore);
        assertThat(userAgreementRepository.count()).isEqualTo(agreementsBefore);
        assertThat(analyticsConsentRepository.count()).isEqualTo(consentsBefore);
        assertThat(events.stream(SignupCompleted.class)).isEmpty();
    }

    @Test
    @DisplayName("같은 카카오 회원번호로 두 번 가입할 수 없다")
    void signUpRejectsDuplicateKakaoId() {
        String kakaoId = newKakaoId();
        signupService.signUp(new SignupCommand(kakaoId, NICKNAME, true, true, true, false, "2026-12-01"));

        assertThatThrownBy(() -> signupService.signUp(
                new SignupCommand(kakaoId, NICKNAME, true, true, true, false, "2026-12-01")))
                .isInstanceOf(SignupService.AlreadySignedUpException.class);
    }

    @Test
    @DisplayName("닉네임은 다른 사람과 같아도 된다(유일 제약 없음)")
    void duplicateNicknameAllowed() {
        SignupResult first = signupService.signUp(
                new SignupCommand(newKakaoId(), NICKNAME, true, true, true, false, "2026-12-01"));
        SignupResult second = signupService.signUp(
                new SignupCommand(newKakaoId(), NICKNAME, true, true, true, false, "2026-12-01"));

        assertThat(userRepository.findById(first.userId()).orElseThrow().getNickname()).isEqualTo(NICKNAME);
        assertThat(userRepository.findById(second.userId()).orElseThrow().getNickname()).isEqualTo(NICKNAME);
    }
}
