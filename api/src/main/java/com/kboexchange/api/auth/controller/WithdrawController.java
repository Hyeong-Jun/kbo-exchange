package com.kboexchange.api.auth.controller;

import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.auth.service.WithdrawFlowService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/me/withdraw — 탈퇴(docs/screens.md MY-01 ④, docs/api/home.md). 본문 없음, CSRF 헤더 필요.
 * 204 를 돌려주고 SESSION 쿠키를 지운다. 거래 기록 삭제는 다음 날 batch 가 한다.
 */
@RestController
public class WithdrawController {

    private final WithdrawFlowService withdrawFlowService;

    public WithdrawController(WithdrawFlowService withdrawFlowService) {
        this.withdrawFlowService = withdrawFlowService;
    }

    @PostMapping("/api/me/withdraw")
    public ResponseEntity<Void> withdraw(@AuthenticationPrincipal AuthenticatedUser user, HttpServletRequest request) {
        withdrawFlowService.withdraw(user.userId(), request);
        return ResponseEntity.noContent().build();
    }
}
