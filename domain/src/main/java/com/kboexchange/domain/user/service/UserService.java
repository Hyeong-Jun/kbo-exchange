package com.kboexchange.domain.user.service;

import com.kboexchange.domain.user.domain.ConsentState;
import com.kboexchange.domain.user.domain.InvalidNicknameException;
import com.kboexchange.domain.user.domain.Nickname;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.domain.UserNotFoundException;
import com.kboexchange.domain.user.dto.MeView;
import com.kboexchange.domain.user.repository.AnalyticsConsentRepository;
import com.kboexchange.domain.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** 사용자 조회와 닉네임 변경. */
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

    /**
     * 운영자인지(tb_users.role = ADMIN, 탈퇴하지 않음). 세션에 넣지 않고 요청마다 DB 에서 읽어, 권한을 빼면 바로 막힌다.
     * 없는 사용자는 false.
     */
    public boolean isAdmin(Long userId) {
        return userRepository.findById(userId).map(User::isAdmin).orElse(false);
    }

    /** 로그인한 사용자 자신의 정보. */
    public MeView me(Long userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        ConsentState consent = analyticsConsentRepository.findById(userId)
                .map(c -> c.getState())
                .orElse(ConsentState.OFF);
        return new MeView(user.getId(), user.getNickname(), consent, user.isInternal(), user.getCreatedAt());
    }

    /**
     * 닉네임을 바꾼다(MY-01 ⑤). 앞뒤 공백을 자르고 규칙을 확인해 저장한다. 순위·멤버 목록은 이 값을 바로 읽는다.
     *
     * @param rawNickname 사용자가 적은 값 그대로
     * @return 저장한 값(앞뒤 공백을 자른 것)
     * @throws InvalidNicknameException 규칙에 맞지 않을 때
     * @throws UserNotFoundException    계정이 없을 때(삭제 배치 뒤)
     */
    @Transactional
    public String changeNickname(Long userId, String rawNickname) {
        User user = userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        user.changeNickname(Nickname.of(rawNickname));
        return user.getNickname();
    }
}
