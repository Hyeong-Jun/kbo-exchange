package com.kboexchange.api.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 세션에 로그인 사용자를 넣거나 뺀다. 카카오 콜백(기존 회원)과 가입 완료 두 곳에서 같은 방식으로 쓴다.
 *
 * <p>Spring Security 6부터 컨텍스트를 자동으로 저장하지 않으므로 {@link SecurityContextRepository}에 직접 저장한다.
 * 로그인 시 세션 ID를 바꿔 세션 고정 공격을 막는다.
 */
@Component
public class SessionAuthenticator {

    public static final String ROLE_USER = "ROLE_USER";

    private final SecurityContextRepository securityContextRepository;
    private final SecurityContextHolderStrategy holderStrategy = SecurityContextHolder.getContextHolderStrategy();

    public SessionAuthenticator(SecurityContextRepository securityContextRepository) {
        this.securityContextRepository = securityContextRepository;
    }

    /** 사용자를 이 세션의 로그인 사용자로 만든다. 가입 대기 표시는 지운다. */
    public void login(Long userId, HttpServletRequest request, HttpServletResponse response) {
        HttpSession session = request.getSession(true);
        session.removeAttribute(SessionKeys.PENDING_KAKAO_ID);
        request.changeSessionId();

        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                new AuthenticatedUser(userId), null, List.of(new SimpleGrantedAuthority(ROLE_USER)));
        SecurityContext context = holderStrategy.createEmptyContext();
        context.setAuthentication(authentication);
        holderStrategy.setContext(context);
        securityContextRepository.saveContext(context, request, response);
    }

    /** 인증 정보를 세션에서 빼고 가입 대기 상태만 남긴다. 카카오 인증은 됐지만 회원이 아닌 사람에게 쓴다. */
    public void holdForSignup(String kakaoId, HttpServletRequest request, HttpServletResponse response) {
        SecurityContext empty = holderStrategy.createEmptyContext();
        holderStrategy.setContext(empty);
        securityContextRepository.saveContext(empty, request, response);
        request.getSession(true).setAttribute(SessionKeys.PENDING_KAKAO_ID, kakaoId);
    }

    /** 세션을 끝낸다. Spring Session이 DB의 행을 지우고 쿠키를 만료시킨다. */
    public void logout(HttpServletRequest request) {
        holderStrategy.clearContext();
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }
}
