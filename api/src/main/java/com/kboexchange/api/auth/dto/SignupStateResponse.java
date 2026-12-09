package com.kboexchange.api.auth.dto;

/** GET /api/auth/signup-state 응답. 가입 대기 세션이면 pending=true 와 현재 약관 버전. */
public record SignupStateResponse(boolean pending, String termsVersion) {

    public static SignupStateResponse none() {
        return new SignupStateResponse(false, null);
    }
}
