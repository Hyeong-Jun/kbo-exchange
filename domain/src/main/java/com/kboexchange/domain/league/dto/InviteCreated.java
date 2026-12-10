package com.kboexchange.domain.league.dto;

/** 새로 만든 초대(POST /api/leagues/{leagueId}/invites). 링크는 api 가 APP_BASE_URL 로 만든다. */
public record InviteCreated(Long inviteId, String inviteCode) {
}
