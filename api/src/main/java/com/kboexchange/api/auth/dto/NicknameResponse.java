package com.kboexchange.api.auth.dto;

/**
 * PUT /api/me/nickname 응답.
 *
 * @param nickname 앞뒤 공백을 잘라 저장한 값
 */
public record NicknameResponse(String nickname) {
}
