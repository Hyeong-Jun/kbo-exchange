package com.kboexchange.api.auth.security;

import com.kboexchange.analytics.signup.domain.SignupFunnelStep;
import com.kboexchange.analytics.signup.service.SignupFunnelRecorder;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.service.LoginLogService;
import com.kboexchange.domain.user.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.time.Clock;
import java.util.Optional;

/**
 * 카카오 인증 성공 뒤 처리(docs/api/auth.md '흐름').
 *
 * <ul>
 *   <li>기존 회원: 세션 로그인, 로그인 기록, next 또는 /home 으로</li>
 *   <li>회원 아님: 세션에 가입 대기만 남기고 /signup/consent 로. 퍼널 KAKAO_AUTH_OK 를 올린다</li>
 *   <li>탈퇴한 회원(삭제 배치 전): 로그인하지 않고 /login?error=withdrawn 으로</li>
 * </ul>
 */
@Component
public class KakaoLoginSuccessHandler implements AuthenticationSuccessHandler {

    public static final String DEFAULT_NEXT = "/home";
    public static final String SIGNUP_CONSENT_PATH = "/signup/consent";
    public static final String WITHDRAWN_PATH = "/login?error=withdrawn";

    private final UserService userService;
    private final LoginLogService loginLogService;
    private final SignupFunnelRecorder funnelRecorder;
    private final SessionAuthenticator sessionAuthenticator;
    private final Clock clock;
    private final RedirectStrategy redirectStrategy = new DefaultRedirectStrategy();

    public KakaoLoginSuccessHandler(UserService userService,
                                    LoginLogService loginLogService,
                                    SignupFunnelRecorder funnelRecorder,
                                    SessionAuthenticator sessionAuthenticator,
                                    Clock clock) {
        this.userService = userService;
        this.loginLogService = loginLogService;
        this.funnelRecorder = funnelRecorder;
        this.sessionAuthenticator = sessionAuthenticator;
        this.clock = clock;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        // user-name-attribute 가 id 이므로 getName() 이 카카오 회원번호다.
        String kakaoId = authentication.getName();
        Optional<User> existing = userService.findByKakaoId(kakaoId);

        if (existing.isEmpty()) {
            sessionAuthenticator.holdForSignup(kakaoId, request, response);
            funnelRecorder.record(SignupFunnelStep.KAKAO_AUTH_OK, clock.instant());
            redirectStrategy.sendRedirect(request, response, SIGNUP_CONSENT_PATH);
            return;
        }

        User user = existing.get();
        if (user.isWithdrawn()) {
            sessionAuthenticator.logout(request);
            redirectStrategy.sendRedirect(request, response, WITHDRAWN_PATH);
            return;
        }

        sessionAuthenticator.login(user.getId(), request, response);
        loginLogService.record(user.getId(), request.getRemoteAddr());
        redirectStrategy.sendRedirect(request, response, consumeNext(request));
    }

    private static String consumeNext(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return DEFAULT_NEXT;
        }
        Object next = session.getAttribute(SessionKeys.AUTH_NEXT);
        session.removeAttribute(SessionKeys.AUTH_NEXT);
        return SafeRedirectPath.of(next instanceof String s ? s : null).orElse(DEFAULT_NEXT);
    }
}
