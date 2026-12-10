package com.kboexchange.api.league.dto;

import com.kboexchange.domain.league.dto.LeagueDetailView;

import java.time.Instant;
import java.util.List;

/** GET /api/leagues/{leagueId} 응답. 다른 사람의 보유·금액은 담지 않는다(LEG-01 ③). */
public record LeagueDetailResponse(Long leagueId,
                                   String name,
                                   long memberCount,
                                   int maxMembers,
                                   String myRole,
                                   List<Member> members) {

    public record Member(Long userId, String nickname, String role, Instant joinedAt) {
    }

    public static LeagueDetailResponse from(LeagueDetailView view) {
        List<Member> members = view.members().stream()
                .map(m -> new Member(m.userId(), m.nickname(), m.role().name(), m.joinedAt()))
                .toList();
        return new LeagueDetailResponse(view.leagueId(), view.name(), view.memberCount(), view.maxMembers(),
                view.myRole().name(), members);
    }
}
