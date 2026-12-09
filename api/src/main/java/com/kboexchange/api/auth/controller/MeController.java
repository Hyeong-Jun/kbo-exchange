package com.kboexchange.api.auth.controller;

import com.kboexchange.api.auth.dto.MeResponse;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.domain.user.service.UserService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/me — 로그인한 사용자 자신의 정보. 프런트가 로그인 여부를 확인하는 데 쓴다. */
@RestController
public class MeController {

    private final UserService userService;

    public MeController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/api/me")
    public MeResponse me(@AuthenticationPrincipal AuthenticatedUser user) {
        return MeResponse.from(userService.me(user.userId()));
    }
}
