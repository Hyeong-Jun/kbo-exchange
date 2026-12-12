package com.kboexchange.api.admin.dto;

import com.kboexchange.domain.market.domain.GameStatus;
import jakarta.validation.constraints.NotNull;

/**
 * POST /api/admin/games/{gameId}/result 요청. CANCELED 면 점수를 보내지 않는다(보내도 쓰지 않는다).
 * 점수 검사(FINAL 인데 없음, 음수)는 도메인이 해서 400 INVALID_SCORE 로 준다.
 */
public record GameResultRequest(@NotNull GameStatus status, Integer homeScore, Integer awayScore) {
}
