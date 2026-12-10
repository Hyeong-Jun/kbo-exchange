package com.kboexchange.api.league.dto;

import com.kboexchange.domain.league.dto.MyLeaguesView;

import java.time.Instant;
import java.util.List;

/** GET /api/leagues 응답. */
public record MyLeaguesResponse(List<Item> leagues, Long lastLeagueId) {

    public record Item(Long leagueId, String name, long memberCount, String myRole, Instant joinedAt) {
    }

    public static MyLeaguesResponse from(MyLeaguesView view) {
        List<Item> items = view.leagues().stream()
                .map(s -> new Item(s.leagueId(), s.name(), s.memberCount(), s.myRole().name(), s.joinedAt()))
                .toList();
        return new MyLeaguesResponse(items, view.lastLeagueId());
    }
}
