package com.kboexchange.domain.order.repository;

import com.kboexchange.domain.order.domain.Order;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    /** 같은 clientOrderId 재요청에 저장된 결과를 돌려주기 위해. */
    Optional<Order> findByClientOrderId(String clientOrderId);
}
