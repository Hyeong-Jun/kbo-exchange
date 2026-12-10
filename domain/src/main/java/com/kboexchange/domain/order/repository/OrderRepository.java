package com.kboexchange.domain.order.repository;

import com.kboexchange.domain.order.domain.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    /** 같은 clientOrderId 재요청에 저장된 결과를 돌려주기 위해. */
    Optional<Order> findByClientOrderId(String clientOrderId);

    long countByUserId(Long userId);

    /** 탈퇴 삭제 배치용. 거절된 주문까지 모두 지운다(익명으로 남기지 않는다). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from Order o where o.userId = :userId")
    int deleteByUserId(@Param("userId") Long userId);
}
