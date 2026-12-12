package com.kboexchange.api.global.config;

import com.kboexchange.api.auth.security.AdminAuthorizationManager;
import com.kboexchange.api.auth.security.JsonAuthErrorHandlers;
import com.kboexchange.api.auth.security.KakaoAuthorizationRequestResolver;
import com.kboexchange.api.auth.security.KakaoLoginFailureHandler;
import com.kboexchange.api.auth.security.KakaoLoginSuccessHandler;
import com.kboexchange.api.auth.security.SpaCsrfTokenRequestHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;

/**
 * 인증 설정(docs/api/auth.md).
 *
 * <ul>
 *   <li>카카오 OAuth2 로그인: /api/auth/kakao → 카카오 → /api/auth/callback/kakao</li>
 *   <li>세션: 서버 세션 + HttpOnly 쿠키(Spring Session JDBC). JWT는 쓰지 않는다</li>
 *   <li>CSRF: XSRF-TOKEN 쿠키 + X-XSRF-TOKEN 헤더. 로그인 없이 부르는 POST /api/events/signup 도 CSRF 는 검사한다</li>
 *   <li>카카오 인증 실패: 사용자가 취소(access_denied)면 /login?error=kakao_cancel, 그 밖은 /login?error=kakao</li>
 *   <li>미인증 API 요청은 302가 아니라 401 JSON</li>
 *   <li>/api/admin/** 는 운영자(tb_users.role = ADMIN)만. 역할은 요청마다 DB 에서 읽는다. 아니면 403 JSON</li>
 * </ul>
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   ClientRegistrationRepository clientRegistrationRepository,
                                                   KakaoLoginSuccessHandler kakaoLoginSuccessHandler,
                                                   SecurityContextRepository securityContextRepository,
                                                   AdminAuthorizationManager adminAuthorizationManager) throws Exception {
        http
                .securityContext(sc -> sc.securityContextRepository(securityContextRepository))
                .csrf(csrf -> csrf
                        .csrfTokenRepository(CookieCsrfTokenRepository.withHttpOnlyFalse())
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/**", "/api/signup").permitAll()
                        // 가입 전 이탈 개수(docs/api/analytics.md). 날짜별 개수만 올리고 식별자는 남기지 않는다.
                        .requestMatchers(HttpMethod.POST, "/api/events/signup").permitAll()
                        // 초대 코드 미리보기는 로그인 없이도 볼 수 있다(docs/api/league.md). 참여(POST)는 로그인 필요.
                        .requestMatchers(HttpMethod.GET, "/api/invites/*").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers("/api/admin/**").access(adminAuthorizationManager)
                        .anyRequest().authenticated())
                .oauth2Login(oauth -> oauth
                        .authorizationEndpoint(a -> a
                                .baseUri(KakaoAuthorizationRequestResolver.AUTHORIZATION_BASE_URI)
                                .authorizationRequestResolver(
                                        new KakaoAuthorizationRequestResolver(clientRegistrationRepository)))
                        .redirectionEndpoint(r -> r.baseUri("/api/auth/callback/*"))
                        .successHandler(kakaoLoginSuccessHandler)
                        .failureHandler(new KakaoLoginFailureHandler()))
                // 로그아웃은 POST /api/auth/logout 컨트롤러가 처리한다. 기본 /logout 은 끈다.
                .logout(logout -> logout.disable())
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .requestCache(cache -> cache.disable())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(JsonAuthErrorHandlers.unauthorized())
                        .accessDeniedHandler(JsonAuthErrorHandlers.forbidden()));
        return http.build();
    }
}
