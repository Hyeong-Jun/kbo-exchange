package com.kboexchange.api.auth.security;

import java.util.Optional;

/** 로그인 뒤 돌아갈 경로 검사. 같은 출처의 절대 경로만 받아 외부 사이트로 보내는 공격을 막는다. */
public final class SafeRedirectPath {

    private SafeRedirectPath() {
    }

    public static Optional<String> of(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return Optional.empty();
        }
        if (!candidate.startsWith("/") || candidate.startsWith("//") || candidate.startsWith("/\\")) {
            return Optional.empty();
        }
        if (candidate.contains("\r") || candidate.contains("\n")) {
            return Optional.empty();
        }
        return Optional.of(candidate);
    }
}
