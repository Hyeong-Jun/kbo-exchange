package com.kboexchange.domain.market.domain;

/** 없는 경기 ID. */
public class GameNotFoundException extends RuntimeException {

    public GameNotFoundException(Long gameId) {
        super("경기를 찾을 수 없습니다: gameId=" + gameId);
    }
}
