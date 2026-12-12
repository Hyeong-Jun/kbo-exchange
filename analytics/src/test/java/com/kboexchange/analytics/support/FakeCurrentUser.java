package com.kboexchange.analytics.support;

import com.kboexchange.analytics.usage.service.CurrentUserIdProvider;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** 테스트용 로그인 사용자. api 모듈에서는 세션에서 읽는다. */
@Component
public class FakeCurrentUser implements CurrentUserIdProvider {

    private volatile Long userId;

    public void set(Long userId) {
        this.userId = userId;
    }

    @Override
    public Optional<Long> currentUserId() {
        return Optional.ofNullable(userId);
    }
}
