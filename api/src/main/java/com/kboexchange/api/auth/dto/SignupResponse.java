package com.kboexchange.api.auth.dto;

/** POST /api/signup 응답. next 는 가입 뒤 프런트가 갈 같은 출처 경로. */
public record SignupResponse(Long userId, String next) {
}
