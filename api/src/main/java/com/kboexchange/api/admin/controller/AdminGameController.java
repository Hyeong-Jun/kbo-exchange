package com.kboexchange.api.admin.controller;

import com.kboexchange.api.admin.dto.GameResultRequest;
import com.kboexchange.api.admin.dto.GameResultResponse;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.domain.settlement.dto.ManualResultCommand;
import com.kboexchange.domain.settlement.service.ManualResultService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;

/**
 * POST /api/admin/games/{gameId}/result — 운영자 수동 정산(docs/api/settlement.md '수동 정산 API').
 * 운영자 확인은 보안 설정({@link com.kboexchange.api.auth.security.AdminAuthorizationManager})이 먼저 한다.
 * 감사 기록에 요청 IP 를 남긴다. 프록시 뒤 실제 IP(X-Forwarded-For)는 배포 환경이 정해지면 서버 설정으로 맞춘다.
 */
@RestController
public class AdminGameController {

    private final ManualResultService manualResultService;
    private final Clock clock;

    public AdminGameController(ManualResultService manualResultService, Clock clock) {
        this.manualResultService = manualResultService;
        this.clock = clock;
    }

    @PostMapping("/api/admin/games/{gameId}/result")
    public GameResultResponse inputResult(@AuthenticationPrincipal AuthenticatedUser user,
                                          @PathVariable Long gameId,
                                          @RequestBody @Valid GameResultRequest body,
                                          HttpServletRequest request) {
        ManualResultCommand command = new ManualResultCommand(user.userId(), gameId, body.status(), body.homeScore(),
                body.awayScore(), request.getRemoteAddr());
        return GameResultResponse.from(manualResultService.input(command, clock.instant()));
    }
}
