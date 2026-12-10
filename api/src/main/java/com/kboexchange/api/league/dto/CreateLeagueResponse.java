package com.kboexchange.api.league.dto;

import com.kboexchange.domain.league.dto.LeagueCreated;

/** POST /api/leagues 응답(201). */
public record CreateLeagueResponse(Long leagueId, String inviteCode) {

    public static CreateLeagueResponse from(LeagueCreated created) {
        return new CreateLeagueResponse(created.leagueId(), created.inviteCode());
    }
}
