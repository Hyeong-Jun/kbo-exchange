package com.kboexchange.api.league.dto;

import jakarta.validation.constraints.NotNull;

/** PUT /api/me/last-league 요청 본문. */
public record LastLeagueRequest(@NotNull Long leagueId) {
}
