package com.kboexchange.api.auth.security;

import com.kboexchange.analytics.usage.service.CurrentUserIdProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** @TrackUsage 가 쓰는 로그인 사용자 ID. 세션의 {@link AuthenticatedUser}에서 읽는다. 로그인 안 했으면 비어 있다. */
@Component
public class SecurityCurrentUserIdProvider implements CurrentUserIdProvider {

    @Override
    public Optional<Long> currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return Optional.ofNullable(user.userId());
        }
        return Optional.empty();
    }
}
