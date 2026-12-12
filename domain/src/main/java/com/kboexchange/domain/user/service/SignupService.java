package com.kboexchange.domain.user.service;

import com.kboexchange.domain.user.domain.AgreementType;
import com.kboexchange.domain.user.domain.AnalyticsConsent;
import com.kboexchange.domain.user.domain.ConsentState;
import com.kboexchange.domain.user.domain.InvalidNicknameException;
import com.kboexchange.domain.user.domain.Nickname;
import com.kboexchange.domain.user.domain.RequiredAgreementMissingException;
import com.kboexchange.domain.user.domain.SignupCompleted;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.domain.UserAgreement;
import com.kboexchange.domain.user.dto.SignupCommand;
import com.kboexchange.domain.user.dto.SignupResult;
import com.kboexchange.domain.user.repository.AnalyticsConsentRepository;
import com.kboexchange.domain.user.repository.UserAgreementRepository;
import com.kboexchange.domain.user.repository.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 가입(USR-01 ④). 닉네임을 넣은 계정, 약관 동의 3건, 사용 통계 동의를 한 트랜잭션으로 만든다.
 * 필수 동의가 하나라도 빠지거나 닉네임이 규칙에 맞지 않으면(USR-01 ⑤) 아무 행도 만들지 않는다.
 * 가입이 끝나면 {@link SignupCompleted} 이벤트를 낸다. 가입 퍼널 개수는 analytics 모듈이 커밋 뒤에 받아 올리고, 실패해도 가입은 성공한다.
 */
@Service
public class SignupService {

    private final UserRepository userRepository;
    private final UserAgreementRepository userAgreementRepository;
    private final AnalyticsConsentRepository analyticsConsentRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public SignupService(UserRepository userRepository,
                         UserAgreementRepository userAgreementRepository,
                         AnalyticsConsentRepository analyticsConsentRepository,
                         ApplicationEventPublisher eventPublisher,
                         Clock clock) {
        this.userRepository = userRepository;
        this.userAgreementRepository = userAgreementRepository;
        this.analyticsConsentRepository = analyticsConsentRepository;
        this.eventPublisher = eventPublisher;
        this.clock = clock;
    }

    /**
     * @throws RequiredAgreementMissingException 필수 동의가 하나라도 빠졌을 때
     * @throws InvalidNicknameException          닉네임이 규칙에 맞지 않을 때(USR-01 ⑤)
     * @throws AlreadySignedUpException          같은 카카오 회원번호로 이미 가입했을 때
     */
    @Transactional
    public SignupResult signUp(SignupCommand command) {
        requireAllRequiredAgreements(command);
        Nickname nickname = Nickname.of(command.nickname());
        if (userRepository.existsByKakaoId(command.kakaoId())) {
            throw new AlreadySignedUpException(command.kakaoId());
        }

        Instant now = clock.instant();
        User user = userRepository.save(User.signUp(command.kakaoId(), nickname, now));

        for (AgreementType type : AgreementType.values()) {
            userAgreementRepository.save(new UserAgreement(user.getId(), type, command.termsVersion(), now));
        }
        analyticsConsentRepository.save(
                new AnalyticsConsent(user.getId(), ConsentState.of(command.analytics()), now));

        eventPublisher.publishEvent(new SignupCompleted(user.getId(), now));
        return new SignupResult(user.getId());
    }

    private static void requireAllRequiredAgreements(SignupCommand command) {
        List<AgreementType> missing = new ArrayList<>();
        if (!command.age()) {
            missing.add(AgreementType.AGE);
        }
        if (!command.terms()) {
            missing.add(AgreementType.TERMS);
        }
        if (!command.privacy()) {
            missing.add(AgreementType.PRIVACY);
        }
        if (!missing.isEmpty()) {
            throw new RequiredAgreementMissingException(missing);
        }
    }

    /** 같은 카카오 회원번호로 이미 가입한 경우. 콜백에서 기존 회원은 로그인으로 처리하므로 보통 나지 않는다. */
    public static class AlreadySignedUpException extends RuntimeException {
        public AlreadySignedUpException(String kakaoId) {
            super("이미 가입한 카카오 계정입니다: " + kakaoId);
        }
    }
}
