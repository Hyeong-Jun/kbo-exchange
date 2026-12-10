package com.kboexchange.api.order.dto;

import com.kboexchange.domain.order.dto.OrderResult;

/**
 * POST /api/orders 거절 응답(200). 거절은 오류가 아니라 결과라 200 이다.
 *
 * @param price 거절 당시 기준가. PRICE_CHANGED 면 프런트가 새 값을 보여 준다
 */
public record OrderRejectedResponse(Long orderId,
                                    String clientOrderId,
                                    String status,
                                    String reason,
                                    String message,
                                    long price) {

    public static OrderRejectedResponse from(OrderResult r) {
        return new OrderRejectedResponse(r.orderId(), r.clientOrderId(), r.status().name(), r.rejectReason().name(),
                r.message(), r.price());
    }
}
