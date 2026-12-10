package com.kboexchange.domain.order.domain;

/** 주문 결과. 지정가가 없어 대기 상태는 없다. */
public enum OrderStatus {
    FILLED,
    REJECTED
}
