package com.kboexchange.api.auth.controller;

import com.kboexchange.api.auth.dto.SignupStateResponse;
import com.kboexchange.api.auth.security.SessionAuthenticator;
import com.kboexchange.api.auth.service.SignupFlowService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 인증 보조 API(docs/api/auth.md). 카카오 인가(/api/auth/kakao)와 콜백(/api/auth/callback/kakao)은
 * Spring Security 필터가 처리하므로 여기 없다.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final SignupFlowService signupFlowService;
    private final SessionAuthenticator sessionAuthenticator;

    public AuthController(SignupFlowService signupFlowService, SessionAuthenticator sessionAuthenticator) {
        this.signupFlowService = signupFlowService;
        this.sessionAuthenticator = sessionAuthenticator;
    }

    /** XSRF-TOKEN 쿠키를 보장한다. 응답 본문은 없다. 쿠키는 CSRF 필터가 모든 요청에서 내린다. */
    @GetMapping("/csrf")
    public ResponseEntity<Void> csrf() {
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/signup-state")
    public SignupStateResponse signupState(HttpServletRequest request) {
        return signupFlowService.state(request);
    }

    /** 세션을 끝낸다. 로그아웃은 로그인 기록에 남기지 않는다. */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        sessionAuthenticator.logout(request);
        return ResponseEntity.noContent().build();
    }
}
