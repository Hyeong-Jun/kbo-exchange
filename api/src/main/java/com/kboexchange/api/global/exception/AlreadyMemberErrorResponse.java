package com.kboexchange.api.global.exception;

/**
 * 409 ALREADY_MEMBER 응답. 공통 { code, message } 에 리그 ID를 더해 프런트가 바로 그 리그로 보낼 수 있게 한다.
 */
public record AlreadyMemberErrorResponse(String code, String message, Long leagueId) {
}
