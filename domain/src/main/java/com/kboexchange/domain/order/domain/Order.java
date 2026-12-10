package com.kboexchange.domain.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * 주문. 테이블 tb_orders(논리 이름 orders). 체결과 거절을 모두 한 행으로 남긴다.
 * 같은 clientOrderId 로 다시 오면 이 행으로 같은 응답을 만든다.
 */
@Entity
@Table(name = "tb_orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 시트를 열 때 만든 UUID. 유일. */
    @Column(name = "client_order_id", nullable = false, unique = true, length = 36, columnDefinition = "CHAR(36)")
    private String clientOrderId;

    @Column(name = "league_id", nullable = false)
    private Long leagueId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "league_member_id", nullable = false)
    private Long leagueMemberId;

    @Column(name = "team_id", nullable = false)
    private Long teamId;

    @Enumerated(EnumType.STRING)
    @Column(name = "side", nullable = false, length = 4)
    private OrderSide side;

    /** 요청 수량(주). 거절된 주문은 0 이하일 수도 있다(INVALID_QTY). */
    @Column(name = "qty", nullable = false)
    private int qty;

    /** 요청 시점 기준가(P). */
    @Column(name = "price", nullable = false)
    private long price;

    /** 주문 금액(P) = qty × price. */
    @Column(name = "amount", nullable = false)
    private long amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 8)
    private OrderStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "reject_reason", length = 20)
    private RejectReason rejectReason;

    /** 체결 뒤 현금(P). 거절이면 null. */
    @Column(name = "cash_after")
    private Long cashAfter;

    /** 체결 뒤 그 구단 보유 수량. 거절이면 null. */
    @Column(name = "qty_after")
    private Integer qtyAfter;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** JPA 전용. */
    protected Order() {
    }

    private Order(String clientOrderId, Long leagueId, Long userId, Long leagueMemberId, Long teamId, OrderSide side,
                  int qty, long price, Instant now) {
        this.clientOrderId = Objects.requireNonNull(clientOrderId, "clientOrderId");
        this.leagueId = Objects.requireNonNull(leagueId, "leagueId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.leagueMemberId = Objects.requireNonNull(leagueMemberId, "leagueMemberId");
        this.teamId = Objects.requireNonNull(teamId, "teamId");
        this.side = Objects.requireNonNull(side, "side");
        this.qty = qty;
        this.price = price;
        this.amount = Math.max(0L, (long) qty * price);
        this.createdAt = Objects.requireNonNull(now, "now");
    }

    /** 체결된 주문. */
    public static Order filled(String clientOrderId, Long leagueId, Long userId, Long leagueMemberId, Long teamId,
                               OrderSide side, int qty, long price, long cashAfter, int qtyAfter, Instant now) {
        Order order = new Order(clientOrderId, leagueId, userId, leagueMemberId, teamId, side, qty, price, now);
        order.status = OrderStatus.FILLED;
        order.cashAfter = cashAfter;
        order.qtyAfter = qtyAfter;
        return order;
    }

    /** 거절된 주문. 이유를 남긴다(분석의 퍼널·거절률). */
    public static Order rejected(String clientOrderId, Long leagueId, Long userId, Long leagueMemberId, Long teamId,
                                 OrderSide side, int qty, long price, RejectReason reason, Instant now) {
        Order order = new Order(clientOrderId, leagueId, userId, leagueMemberId, teamId, side, qty, price, now);
        order.status = OrderStatus.REJECTED;
        order.rejectReason = Objects.requireNonNull(reason, "reason");
        return order;
    }

    public boolean isFilled() {
        return status == OrderStatus.FILLED;
    }

    public Long getId() {
        return id;
    }

    public String getClientOrderId() {
        return clientOrderId;
    }

    public Long getLeagueId() {
        return leagueId;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getLeagueMemberId() {
        return leagueMemberId;
    }

    public Long getTeamId() {
        return teamId;
    }

    public OrderSide getSide() {
        return side;
    }

    public int getQty() {
        return qty;
    }

    public long getPrice() {
        return price;
    }

    public long getAmount() {
        return amount;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public RejectReason getRejectReason() {
        return rejectReason;
    }

    public Long getCashAfter() {
        return cashAfter;
    }

    public Integer getQtyAfter() {
        return qtyAfter;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
