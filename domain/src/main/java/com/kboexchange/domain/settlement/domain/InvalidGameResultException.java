package com.kboexchange.domain.settlement.domain;

/** 정산할 수 없는 결과(점수 없음, 음수 점수, 종료 전 등). */
public class InvalidGameResultException extends RuntimeException {

    public InvalidGameResultException(String reason) {
        super(reason);
    }
}
