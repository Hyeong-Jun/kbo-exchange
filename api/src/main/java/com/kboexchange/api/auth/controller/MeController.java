package com.kboexchange.api.auth.controller;

import com.kboexchange.api.auth.dto.MeResponse;
import com.kboexchange.api.auth.dto.NicknameRequest;
import com.kboexchange.api.auth.dto.NicknameResponse;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.domain.user.service.UserService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 로그인한 사용자 자신의 정보.
 *
 * <ul>
 *   <li>GET /api/me — 프런트가 로그인 여부를 확인하는 데도 쓴다</li>
 *   <li>PUT /api/me/nickname — 닉네임 변경(MY-01 ⑤). 닉네임은 분석 기록에 넣지 않으므로 @TrackUsage 를 붙이지 않는다</li>
 * </ul>
 */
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

    @PutMapping("/api/me/nickname")
    public NicknameResponse changeNickname(@AuthenticationPrincipal AuthenticatedUser user,
                                           @RequestBody @Valid NicknameRequest body) {
        return new NicknameResponse(userService.changeNickname(user.userId(), body.nickname()));
    }
}
