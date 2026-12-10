package com.kboexchange.domain.order.dto;

import com.kboexchange.domain.order.domain.Order;
import com.kboexchange.domain.order.domain.OrderSide;
import com.kboexchange.domain.order.domain.OrderStatus;
import com.kboexchange.domain.order.domain.RejectReason;

/**
 * 주문 결과. 거절은 예외가 아니라 결과다(거절도 tb_orders 에 남으므로).
 *
 * @param price        체결 가격 또는 거절 당시 기준가(P)
 * @param rejectReason 거절 이유. 체결이면 null
 * @param cashAfter    체결 뒤 현금. 거절이면 null
 * @param qtyAfter     체결 뒤 보유 수량. 거절이면 null
 */
public record OrderResult(Long orderId,
                          String clientOrderId,
                          OrderStatus status,
                          OrderSide side,
                          int qty,
                          long price,
                          long amount,
                          RejectReason rejectReason,
                          Long cashAfter,
                          Integer qtyAfter) {

    public static OrderResult from(Order order) {
        return new OrderResult(order.getId(), order.getClientOrderId(), order.getStatus(), order.getSide(),
                order.getQty(), order.getPrice(), order.getAmount(), order.getRejectReason(), order.getCashAfter(),
                order.getQtyAfter());
    }

    public boolean isFilled() {
        return status == OrderStatus.FILLED;
    }

    /** 거절 문구. 체결이면 null. */
    public String message() {
        return rejectReason == null ? null : rejectReason.message();
    }
}
