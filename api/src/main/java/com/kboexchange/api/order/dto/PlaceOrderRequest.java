package com.kboexchange.api.order.dto;

import com.kboexchange.domain.order.domain.OrderSide;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * POST /api/orders 요청 본문(docs/api/market.md).
 * qty 의 1주 이상 규칙은 도메인이 INVALID_QTY 거절로 남기므로 여기서는 값이 있는지만 본다.
 *
 * @param clientOrderId 시트를 열 때 만든 UUID
 * @param expectedPrice 시트를 열 때 본 기준가. 선택. 다르면 PRICE_CHANGED
 */
public record PlaceOrderRequest(@NotNull Long leagueId,
                                @NotNull Long teamId,
                                @NotNull OrderSide side,
                                @NotNull Integer qty,
                                @NotNull
                                @Pattern(regexp = "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$",
                                        message = "clientOrderId 는 UUID 여야 합니다")
                                String clientOrderId,
                                Long expectedPrice) {
}
