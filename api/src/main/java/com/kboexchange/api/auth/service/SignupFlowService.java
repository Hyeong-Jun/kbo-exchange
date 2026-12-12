package com.kboexchange.api.auth.service;

import com.kboexchange.api.auth.dto.SignupRequest;
import com.kboexchange.api.auth.dto.SignupResponse;
import com.kboexchange.api.auth.dto.SignupStateResponse;
import com.kboexchange.api.auth.security.SafeRedirectPath;
import com.kboexchange.api.auth.security.SessionAuthenticator;
import com.kboexchange.api.auth.security.SessionKeys;
import com.kboexchange.api.global.exception.ApiException;
import com.kboexchange.domain.user.dto.SignupCommand;
import com.kboexchange.domain.user.dto.SignupResult;
import com.kboexchange.domain.user.service.LoginLogService;
import com.kboexchange.domain.user.service.SignupService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 가입 흐름의 세션 쪽 처리. 가입 대기 상태 확인 → 가입(domain) → 세션 로그인 → 로그인 기록 → 다음 경로.
 * 업무 트랜잭션은 {@link SignupService} 안에서 끝나고, 세션 처리는 그 밖에서 한다.
 */
@Service
public class SignupFlowService {

    /** 가입 뒤 기본으로 가는 곳(USR-01 ④: 초대 링크가 없으면 리그 만들기). */
    public static final String DEFAULT_NEXT_AFTER_SIGNUP = "/leagues/new";

    private final SignupService signupService;
    private final LoginLogService loginLogService;
    private final SessionAuthenticator sessionAuthenticator;
    private final TermsProperties termsProperties;

    public SignupFlowService(SignupService signupService,
                             LoginLogService loginLogService,
                             SessionAuthenticator sessionAuthenticator,
                             TermsProperties termsProperties) {
        this.signupService = signupService;
        this.loginLogService = loginLogService;
        this.sessionAuthenticator = sessionAuthenticator;
        this.termsProperties = termsProperties;
    }

    public SignupStateResponse state(HttpServletRequest request) {
        return pendingKakaoId(request)
                .map(id -> new SignupStateResponse(true, termsProperties.version()))
                .orElse(SignupStateResponse.none());
    }

    public SignupResponse signUp(SignupRequest body, HttpServletRequest request, HttpServletResponse response) {
        String kakaoId = pendingKakaoId(request).orElseThrow(() -> new ApiException(
                HttpStatus.UNAUTHORIZED, "SIGNUP_SESSION_MISSING", "카카오 로그인부터 다시 해 주세요."));

        if (!termsProperties.version().equals(body.termsVersion())) {
            throw new ApiException(HttpStatus.CONFLICT, "TERMS_VERSION_OUTDATED",
                    "약관이 바뀌었어요. 화면을 새로고침한 뒤 다시 동의해 주세요.");
        }

        SignupRequest.Agreements a = body.agreements();
        SignupResult result = signupService.signUp(new SignupCommand(
                kakaoId, body.nickname(), a.age(), a.terms(), a.privacy(), a.analytics(), body.termsVersion()));

        String next = consumeNext(request);
        sessionAuthenticator.login(result.userId(), request, response);
        loginLogService.record(result.userId(), request.getRemoteAddr());
        return new SignupResponse(result.userId(), next);
    }

    private static java.util.Optional<String> pendingKakaoId(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return java.util.Optional.empty();
        }
        Object value = session.getAttribute(SessionKeys.PENDING_KAKAO_ID);
        return value instanceof String s && !s.isBlank() ? java.util.Optional.of(s) : java.util.Optional.empty();
    }

    private static String consumeNext(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) {
            return DEFAULT_NEXT_AFTER_SIGNUP;
        }
        Object next = session.getAttribute(SessionKeys.AUTH_NEXT);
        session.removeAttribute(SessionKeys.AUTH_NEXT);
        return SafeRedirectPath.of(next instanceof String s ? s : null).orElse(DEFAULT_NEXT_AFTER_SIGNUP);
    }
}
