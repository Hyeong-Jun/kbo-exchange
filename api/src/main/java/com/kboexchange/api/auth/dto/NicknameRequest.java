package com.kboexchange.api.auth.dto;

import jakarta.validation.constraints.NotNull;

/**
 * PUT /api/me/nickname 요청 본문(docs/api/auth.md). 빠지거나 null 이면 400 INVALID_REQUEST.
 * 규칙은 domain 이 검사해 400 INVALID_NICKNAME 으로 거부한다(빈 문자열·공백만 있는 값도 여기에 든다).
 */
public record NicknameRequest(@NotNull String nickname) {
}
