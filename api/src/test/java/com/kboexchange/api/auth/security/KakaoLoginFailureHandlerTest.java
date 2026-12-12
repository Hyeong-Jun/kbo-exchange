package com.kboexchange.api.auth.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;

import static org.assertj.core.api.Assertions.assertThat;

/** 카카오 로그인 실패 이동(docs/api/analytics.md '가입 전 이탈 개수'): 사용자가 취소했는지 프런트가 알 수 있게 한다. */
class KakaoLoginFailureHandlerTest {

    private String redirect(Exception e) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        new KakaoLoginFailureHandler().onAuthenticationFailure(new MockHttpServletRequest(), response,
                (org.springframework.security.core.AuthenticationException) e);
        return response.getRedirectedUrl();
    }

    @Test
    @DisplayName("카카오 동의 화면에서 취소(access_denied)하면 /login?error=kakao_cancel")
    void cancel() throws Exception {
        assertThat(redirect(new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.ACCESS_DENIED))))
                .isEqualTo("/login?error=kakao_cancel");
    }

    @Test
    @DisplayName("그 밖의 실패는 /login?error=kakao")
    void otherFailures() throws Exception {
        assertThat(redirect(new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.SERVER_ERROR))))
                .isEqualTo("/login?error=kakao");
        assertThat(redirect(new BadCredentialsException("x"))).isEqualTo("/login?error=kakao");
    }
}
