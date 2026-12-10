package com.kboexchange.domain.league.dto;

/** 리그를 만든 결과. 첫 초대 코드를 함께 돌려준다(POST /api/leagues). */
public record LeagueCreated(Long leagueId, String inviteCode) {
}
