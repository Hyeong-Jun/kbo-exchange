package com.kboexchange.domain.league.dto;

import com.kboexchange.domain.league.domain.LeagueRole;

import java.time.Instant;
import java.util.List;

/**
 * 내가 들어간 리그 목록(GET /api/leagues). 들어간 순서.
 *
 * @param lastLeagueId 마지막으로 본 리그. 없으면 null
 */
public record MyLeaguesView(List<Summary> leagues, Long lastLeagueId) {

    /** 리그 한 줄. */
    public record Summary(Long leagueId, String name, long memberCount, LeagueRole myRole, Instant joinedAt) {
    }
}
