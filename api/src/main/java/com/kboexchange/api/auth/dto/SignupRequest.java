package com.kboexchange.api.auth.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** POST /api/signup 요청 본문(docs/api/auth.md). */
public record SignupRequest(@NotNull @Valid Agreements agreements,
                            @NotBlank String termsVersion) {

    /** 동의 항목. 필수 3개는 서버가 모두 true 인지 다시 검사한다(USR-01 ②). */
    public record Agreements(@NotNull Boolean age,
                             @NotNull Boolean terms,
                             @NotNull Boolean privacy,
                             @NotNull Boolean analytics) {
    }
}
