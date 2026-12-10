package com.kboexchange.domain.league.domain;

/** 이미 들어가 있는 리그에 다시 들어오려 할 때. 프런트가 바로 그 리그로 보낼 수 있게 리그 ID를 함께 준다. */
public class AlreadyLeagueMemberException extends RuntimeException {

    private final Long leagueId;

    public AlreadyLeagueMemberException(Long leagueId, Long userId) {
        super("이미 리그 멤버입니다: leagueId=" + leagueId + ", userId=" + userId);
        this.leagueId = leagueId;
    }

    public Long getLeagueId() {
        return leagueId;
    }
}
