package com.kboexchange.api.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.web.DefaultRedirectStrategy;
import org.springframework.security.web.RedirectStrategy;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

import java.io.IOException;

/**
 * 카카오 인증 실패 뒤 로그인 화면으로 보낸다(docs/api/analytics.md '가입 전 이탈 개수').
 * 사용자가 카카오 동의 화면에서 취소했으면(OAuth 오류 access_denied) /login?error=kakao_cancel, 그 밖은 /login?error=kakao.
 * 프런트는 이 값으로 가입 전 이탈 이유(kakao_cancel, other)를 정하고, 안내 문구는 둘 다 같은 것을 쓴다.
 */
public class KakaoLoginFailureHandler implements AuthenticationFailureHandler {

    public static final String FAILURE_PATH = "/login?error=kakao";
    public static final String CANCEL_PATH = "/login?error=kakao_cancel";

    private final RedirectStrategy redirectStrategy = new DefaultRedirectStrategy();

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        redirectStrategy.sendRedirect(request, response, pathFor(exception));
    }

    static String pathFor(AuthenticationException exception) {
        if (exception instanceof OAuth2AuthenticationException oauth
                && OAuth2ErrorCodes.ACCESS_DENIED.equals(oauth.getError().getErrorCode())) {
            return CANCEL_PATH;
        }
        return FAILURE_PATH;
    }
}
