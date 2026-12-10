package com.kboexchange.domain.league.domain;

/** 리그 이름이 비었거나 2~20자가 아닐 때. */
public class InvalidLeagueNameException extends RuntimeException {

    public InvalidLeagueNameException(String name) {
        super("리그 이름은 2~20자여야 합니다: '" + name + "'");
    }
}
