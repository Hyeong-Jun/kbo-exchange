package com.kboexchange.api.league.dto;

/** POST /api/leagues/{leagueId}/invites 응답(201). url 은 `{APP_BASE_URL}/invite/{code}`. */
public record InviteCreatedResponse(Long inviteId, String inviteCode, String url) {
}
