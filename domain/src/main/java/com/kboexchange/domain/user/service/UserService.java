package com.kboexchange.domain.user.service;

import com.kboexchange.domain.user.domain.ConsentState;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.domain.UserNotFoundException;
import com.kboexchange.domain.user.dto.MeView;
import com.kboexchange.domain.user.repository.AnalyticsConsentRepository;
import com.kboexchange.domain.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** 사용자 조회. */
@Service
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository userRepository;
    private final AnalyticsConsentRepository analyticsConsentRepository;

    public UserService(UserRepository userRepository, AnalyticsConsentRepository analyticsConsentRepository) {
        this.userRepository = userRepository;
        this.analyticsConsentRepository = analyticsConsentRepository;
    }

    /** 카카오 회원번호로 찾는다. 콜백에서 기존 회원인지 가를 때 쓴다. */
    public Optional<User> findByKakaoId(String kakaoId) {
        return userRepository.findByKakaoId(kakaoId);
    }

    /** 로그인한 사용자 자신의 정보. */
    public MeView me(Long userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        ConsentState consent = analyticsConsentRepository.findById(userId)
                .map(c -> c.getState())
                .orElse(ConsentState.OFF);
        return new MeView(user.getId(), user.getNickname(), consent, user.isInternal(), user.getCreatedAt());
    }
}
