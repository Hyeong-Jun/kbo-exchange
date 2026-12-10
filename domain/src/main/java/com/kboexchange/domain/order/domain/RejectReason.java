package com.kboexchange.domain.order.domain;

/** 주문 거절 이유(tb_orders.reject_reason). 문구는 ORD-01 ④의 안내를 그대로 쓴다. */
public enum RejectReason {
    TRADING_CLOSED("방금 거래가 마감됐어요. 정산이 끝나면 다시 거래할 수 있어요."),
    INSUFFICIENT_CASH("보유 현금이 모자라요."),
    INSUFFICIENT_QTY("보유 수량보다 많이 팔 수 없어요."),
    PRICE_CHANGED("기준가가 바뀌었어요. 바뀐 가격을 확인하고 다시 주문해 주세요."),
    INVALID_QTY("수량은 1주 이상이어야 해요.");

    private final String message;

    RejectReason(String message) {
        this.message = message;
    }

    /** 사용자에게 그대로 보여 줄 한국어 문장. */
    public String message() {
        return message;
    }
}
