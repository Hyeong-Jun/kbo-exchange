package com.kboexchange.domain.market.domain;

/** 구단의 기준가 행이 하나도 없을 때. 시즌 시작(개막가 입력)이 안 된 상태라 주문을 받을 수 없다. */
public class PriceNotAvailableException extends RuntimeException {

    public PriceNotAvailableException(Long teamId) {
        super("기준가가 없습니다: teamId=" + teamId);
    }
}
