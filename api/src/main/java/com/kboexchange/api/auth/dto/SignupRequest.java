package com.kboexchange.api.auth.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * POST /api/signup 요청 본문(docs/api/auth.md).
 * nickname 이 빠지거나 null 이면 400 INVALID_REQUEST. 규칙(앞뒤 공백을 자른 뒤 한글·영문·숫자 2~10자)은 domain 이 검사해
 * 400 INVALID_NICKNAME 으로 거부한다(빈 문자열·공백만 있는 값도 여기에 든다).
 */
public record SignupRequest(@NotNull String nickname,
                            @NotNull @Valid Agreements agreements,
                            @NotBlank String termsVersion) {

    /** 동의 항목. 필수 3개는 서버가 모두 true 인지 다시 검사한다(USR-01 ②). */
    public record Agreements(@NotNull Boolean age,
                             @NotNull Boolean terms,
                             @NotNull Boolean privacy,
                             @NotNull Boolean analytics) {
    }
}
