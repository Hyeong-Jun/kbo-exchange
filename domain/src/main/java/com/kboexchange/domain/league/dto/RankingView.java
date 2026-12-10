package com.kboexchange.domain.league.dto;

import java.time.Instant;

/**
 * GET /api/leagues/{leagueId}/ranking 응답 재료(docs/api/home.md '순위 응답').
 *
 * @param league   리그 요약. memberCount 는 탈퇴하지 않은 멤버 수
 * @param ranking  순위표(basis, asOf, rows)
 * @param myUserId 보는 사람. 화면이 내 행을 강조한다
 */
public record RankingView(Instant serverTime, LeagueInfo league, LeagueRanking ranking, Long myUserId) {

    public record LeagueInfo(Long leagueId, String name, long memberCount, int maxMembers) {
    }
}
