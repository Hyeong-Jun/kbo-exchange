package com.kboexchange.domain.market.domain;

/** 없는 구단 ID. */
public class TeamNotFoundException extends RuntimeException {

    public TeamNotFoundException(Long teamId) {
        super("구단을 찾을 수 없습니다: teamId=" + teamId);
    }
}
