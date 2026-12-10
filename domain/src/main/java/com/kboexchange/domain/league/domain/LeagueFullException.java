package com.kboexchange.domain.league.domain;

/** 리그가 정원에 닿아 더 들어올 수 없을 때. 초대 코드는 만료되지 않지만 이때는 참여를 거절한다. */
public class LeagueFullException extends RuntimeException {

    private final Long leagueId;

    public LeagueFullException(Long leagueId, int maxMembers) {
        super("리그가 가득 찼습니다: leagueId=" + leagueId + ", 정원=" + maxMembers);
        this.leagueId = leagueId;
    }

    public Long getLeagueId() {
        return leagueId;
    }
}
