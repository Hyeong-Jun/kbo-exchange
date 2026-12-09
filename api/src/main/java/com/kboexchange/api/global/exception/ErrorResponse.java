package com.kboexchange.api.global.exception;

/**
 * 모든 오류 응답의 형식(docs/api/auth.md).
 *
 * @param code    UPPER_SNAKE 코드. 프런트가 분기할 때 쓴다
 * @param message 사용자에게 그대로 보여 줄 한국어 문장
 */
public record ErrorResponse(String code, String message) {
}
