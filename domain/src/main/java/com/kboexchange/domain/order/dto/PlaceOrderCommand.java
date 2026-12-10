package com.kboexchange.domain.order.dto;

import com.kboexchange.domain.order.domain.OrderSide;

/**
 * 주문 요청(POST /api/orders).
 *
 * @param clientOrderId 시트를 열 때 만든 UUID. 같은 값은 두 번째도 첫 결과를 돌려준다
 * @param expectedPrice 시트를 열 때 본 기준가. 지금 기준가와 다르면 PRICE_CHANGED 로 거절. 없으면 검사하지 않는다
 */
public record PlaceOrderCommand(Long userId,
                                Long leagueId,
                                Long teamId,
                                OrderSide side,
                                int qty,
                                String clientOrderId,
                                Long expectedPrice) {
}
