package com.kboexchange.api.order.dto;

import com.kboexchange.domain.order.dto.OrderResult;

/** POST /api/orders 체결 응답(201). */
public record OrderFilledResponse(Long orderId,
                                  String clientOrderId,
                                  String status,
                                  String side,
                                  int qty,
                                  long price,
                                  long amount,
                                  long cashAfter,
                                  int qtyAfter) {

    public static OrderFilledResponse from(OrderResult r) {
        return new OrderFilledResponse(r.orderId(), r.clientOrderId(), r.status().name(), r.side().name(), r.qty(),
                r.price(), r.amount(), r.cashAfter(), r.qtyAfter());
    }
}
