package com.kboexchange.domain.order.domain;

/** 같은 clientOrderId 를 다른 사용자가 이미 썼을 때. UUID 라 실제로는 거의 일어나지 않지만 남의 주문 결과를 돌려주면 안 된다. */
public class ClientOrderIdConflictException extends RuntimeException {

    public ClientOrderIdConflictException(String clientOrderId) {
        super("이미 다른 사용자가 쓴 clientOrderId: " + clientOrderId);
    }
}
