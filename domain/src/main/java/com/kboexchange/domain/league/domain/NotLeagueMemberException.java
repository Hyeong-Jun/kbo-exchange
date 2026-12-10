package com.kboexchange.domain.league.domain;

/** 멤버가 아닌 리그를 보거나 바꾸려 할 때. 리그 안 정보는 멤버에게만 보인다(LEG-01 ③). */
public class NotLeagueMemberException extends RuntimeException {

    public NotLeagueMemberException(Long leagueId, Long userId) {
        super("리그 멤버가 아닙니다: leagueId=" + leagueId + ", userId=" + userId);
    }
}
