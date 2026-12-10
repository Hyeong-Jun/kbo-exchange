package com.kboexchange.api.order.controller;

import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.order.dto.OrderFilledResponse;
import com.kboexchange.api.order.dto.OrderRejectedResponse;
import com.kboexchange.api.order.dto.PlaceOrderRequest;
import com.kboexchange.domain.order.dto.OrderResult;
import com.kboexchange.domain.order.dto.PlaceOrderCommand;
import com.kboexchange.domain.order.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * POST /api/orders — 지금 기준가로 즉시 체결(ORD-01). 체결 201, 거절 200(거절도 결과다).
 * 같은 clientOrderId 재요청은 저장된 결과를 같은 상태 코드로 돌려준다.
 */
@RestController
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping("/api/orders")
    public ResponseEntity<?> place(@AuthenticationPrincipal AuthenticatedUser user,
                                   @RequestBody @Valid PlaceOrderRequest body) {
        OrderResult result = orderService.place(new PlaceOrderCommand(user.userId(), body.leagueId(), body.teamId(),
                body.side(), body.qty(), body.clientOrderId().toLowerCase(), body.expectedPrice()));
        if (result.isFilled()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(OrderFilledResponse.from(result));
        }
        return ResponseEntity.ok(OrderRejectedResponse.from(result));
    }
}
