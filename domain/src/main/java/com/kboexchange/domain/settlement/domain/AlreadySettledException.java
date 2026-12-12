package com.kboexchange.domain.settlement.domain;

/** 이미 정산된 경기. 정산 결과는 고치지 않는다(정정 절차는 설계에 없다). */
public class AlreadySettledException extends RuntimeException {

    public AlreadySettledException(Long gameId) {
        super("이미 정산된 경기입니다: gameId=" + gameId);
    }
}
