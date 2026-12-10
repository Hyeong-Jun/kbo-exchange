package com.kboexchange.domain.league.domain;

/** 리그 ID로 찾았는데 없을 때. */
public class LeagueNotFoundException extends RuntimeException {

    public LeagueNotFoundException(Long leagueId) {
        super("리그를 찾을 수 없습니다: id=" + leagueId);
    }
}
