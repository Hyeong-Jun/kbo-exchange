package com.kboexchange.domain.settlement.dto;

import com.kboexchange.domain.market.domain.GameStatus;

/**
 * 운영자 수동 입력(POST /api/admin/games/{gameId}/result).
 *
 * @param status    FINAL 또는 CANCELED
 * @param homeScore FINAL 일 때만. CANCELED 면 무시
 * @param ip        감사 기록에 남길 요청 IP
 */
public record ManualResultCommand(Long adminUserId, Long gameId, GameStatus status, Integer homeScore,
                                  Integer awayScore, String ip) {
}
