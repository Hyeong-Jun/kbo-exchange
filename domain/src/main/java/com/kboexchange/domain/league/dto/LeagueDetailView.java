package com.kboexchange.domain.league.dto;

import com.kboexchange.domain.league.domain.LeagueRole;

import java.time.Instant;
import java.util.List;

/**
 * 리그 하나와 멤버 목록(GET /api/leagues/{leagueId}). 멤버에게만 보인다.
 * 다른 사람의 보유·금액은 담지 않는다(LEG-01 ③).
 */
public record LeagueDetailView(Long leagueId,
                               String name,
                               long memberCount,
                               int maxMembers,
                               LeagueRole myRole,
                               List<Member> members) {

    /** 멤버 한 줄. 닉네임은 아직 없을 수 있다. */
    public record Member(Long userId, String nickname, LeagueRole role, Instant joinedAt) {
    }
}
