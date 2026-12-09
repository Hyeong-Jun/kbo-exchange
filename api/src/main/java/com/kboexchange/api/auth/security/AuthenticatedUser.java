package com.kboexchange.api.auth.security;

import java.io.Serial;
import java.io.Serializable;

/**
 * 세션에 들어가는 로그인 사용자. 사용자 ID만 담는다.
 * Spring Session JDBC가 세션을 직렬화해 저장하므로 Serializable이어야 한다.
 */
public record AuthenticatedUser(Long userId) implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;
}
