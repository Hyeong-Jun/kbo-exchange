package com.kboexchange.api.auth.security;

import org.springframework.security.core.AuthenticatedPrincipal;

import java.io.Serial;
import java.io.Serializable;

/**
 * 세션에 들어가는 로그인 사용자. 사용자 ID만 담는다.
 * Spring Session JDBC가 세션을 직렬화해 저장하므로 Serializable이어야 한다.
 *
 * <p>{@link AuthenticatedPrincipal#getName()}이 사용자 ID 문자열을 돌려주므로 Spring Session이 세션 행의
 * PRINCIPAL_NAME 에 그 값을 적는다. 탈퇴 때 그 사람의 세션을 모두 찾아 지우는 데 쓴다(docs/api/home.md).
 */
public record AuthenticatedUser(Long userId) implements AuthenticatedPrincipal, Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 세션 저장소의 PRINCIPAL_NAME. 사용자 ID 문자열. */
    public static String principalNameOf(Long userId) {
        return String.valueOf(userId);
    }

    @Override
    public String getName() {
        return principalNameOf(userId);
    }
}
