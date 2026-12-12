package com.kboexchange.api.auth.security;

import com.kboexchange.domain.user.service.UserService;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

/**
 * /api/admin/** 권한 확인. 로그인한 사용자의 역할(tb_users.role)을 요청마다 DB 에서 읽는다(docs/api/settlement.md
 * '수동 정산 API'). 세션에 역할을 넣지 않으므로 DB 에서 권한을 빼면 다음 요청부터 바로 막힌다.
 * 로그인하지 않았으면 거부 → 401(진입점), 로그인했는데 운영자가 아니면 거부 → 403.
 */
@Component
public class AdminAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {

    private final UserService userService;

    public AdminAuthorizationManager(UserService userService) {
        this.userService = userService;
    }

    @Override
    public AuthorizationResult authorize(Supplier<? extends Authentication> authentication,
                                         RequestAuthorizationContext context) {
        Authentication auth = authentication.get();
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof AuthenticatedUser user)) {
            return new AuthorizationDecision(false);
        }
        return new AuthorizationDecision(userService.isAdmin(user.userId()));
    }
}
