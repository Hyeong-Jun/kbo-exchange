package com.kboexchange.domain.settlement.domain;

/** 아직 시작하지 않은 경기에 결과를 넣으려 했다. */
public class GameNotStartedException extends RuntimeException {

    public GameNotStartedException(Long gameId) {
        super("아직 시작하지 않은 경기입니다: gameId=" + gameId);
    }
}
