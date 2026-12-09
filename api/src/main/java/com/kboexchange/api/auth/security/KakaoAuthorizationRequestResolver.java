package com.kboexchange.api.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * GET /api/auth/kakao 만 카카오 인가 요청으로 다룬다.
 *
 * <p>기본 리졸버는 /api/auth/{registrationId} 모양을 모두 잡아서 /api/auth/csrf 같은 다른 경로를
 * 알 수 없는 registrationId로 보고 400을 낸다. 그래서 정확한 경로만 위임한다.
 * 같은 자리에서 ?next= 를 읽어 세션에 둔다(초대 링크로 들어온 사람을 가입 뒤 그 리그로 보내기 위해).
 */
public class KakaoAuthorizationRequestResolver implements OAuth2AuthorizationRequestResolver {

    public static final String AUTHORIZATION_BASE_URI = "/api/auth";
    public static final String KAKAO_REGISTRATION_ID = "kakao";

    private final DefaultOAuth2AuthorizationRequestResolver delegate;
    private final RequestMatcher kakaoMatcher = PathPatternRequestMatcher.withDefaults()
            .matcher(HttpMethod.GET, AUTHORIZATION_BASE_URI + "/" + KAKAO_REGISTRATION_ID);

    public KakaoAuthorizationRequestResolver(ClientRegistrationRepository clientRegistrationRepository) {
        this.delegate = new DefaultOAuth2AuthorizationRequestResolver(clientRegistrationRepository, AUTHORIZATION_BASE_URI);
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
        if (!kakaoMatcher.matches(request)) {
            return null;
        }
        rememberNext(request);
        return delegate.resolve(request);
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String clientRegistrationId) {
        if (!KAKAO_REGISTRATION_ID.equals(clientRegistrationId)) {
            return null;
        }
        rememberNext(request);
        return delegate.resolve(request, clientRegistrationId);
    }

    private static void rememberNext(HttpServletRequest request) {
        SafeRedirectPath.of(request.getParameter("next"))
                .ifPresent(next -> request.getSession(true).setAttribute(SessionKeys.AUTH_NEXT, next));
    }
}
