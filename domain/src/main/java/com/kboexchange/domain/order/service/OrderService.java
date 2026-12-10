package com.kboexchange.domain.order.service;

import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.market.domain.PriceNotAvailableException;
import com.kboexchange.domain.market.domain.TeamNotFoundException;
import com.kboexchange.domain.market.domain.TeamPrice;
import com.kboexchange.domain.market.repository.TeamPriceRepository;
import com.kboexchange.domain.market.repository.TeamRepository;
import com.kboexchange.domain.market.service.TradingHaltService;
import com.kboexchange.domain.order.domain.ClientOrderIdConflictException;
import com.kboexchange.domain.order.domain.Holding;
import com.kboexchange.domain.order.domain.Order;
import com.kboexchange.domain.order.domain.OrderSide;
import com.kboexchange.domain.order.domain.RejectReason;
import com.kboexchange.domain.order.dto.OrderResult;
import com.kboexchange.domain.order.dto.PlaceOrderCommand;
import com.kboexchange.domain.order.repository.HoldingRepository;
import com.kboexchange.domain.order.repository.OrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 주문 체결(ORD-01, docs/api/market.md '주문').
 *
 * <p>한 트랜잭션에서: 리그 멤버 행을 잠그고 → 같은 clientOrderId 면 저장된 결과를 돌려주고 →
 * 마감·수량·기준가·잔액·보유를 검사해 거절이면 REJECTED 행을 남기고 → 체결이면 현금과 보유를 바꾸고 FILLED 행을 남긴다.
 * 멤버 행을 잠그므로 같은 사람의 동시 주문은 줄을 서고, 잔고가 두 번 쓰이지 않는다.
 */
@Service
@Transactional
public class OrderService {

    private final LeagueMemberRepository memberRepository;
    private final TeamRepository teamRepository;
    private final TeamPriceRepository priceRepository;
    private final HoldingRepository holdingRepository;
    private final OrderRepository orderRepository;
    private final TradingHaltService haltService;
    private final Clock clock;

    public OrderService(LeagueMemberRepository memberRepository,
                        TeamRepository teamRepository,
                        TeamPriceRepository priceRepository,
                        HoldingRepository holdingRepository,
                        OrderRepository orderRepository,
                        TradingHaltService haltService,
                        Clock clock) {
        this.memberRepository = memberRepository;
        this.teamRepository = teamRepository;
        this.priceRepository = priceRepository;
        this.holdingRepository = holdingRepository;
        this.orderRepository = orderRepository;
        this.haltService = haltService;
        this.clock = clock;
    }

    /**
     * 주문을 넣는다. 거절은 결과로 돌려주고 예외를 던지지 않는다.
     *
     * @throws NotLeagueMemberException       리그 멤버가 아님(403)
     * @throws TeamNotFoundException          없는 구단(404)
     * @throws PriceNotAvailableException     기준가 행이 없음(시즌 시작 전)
     * @throws ClientOrderIdConflictException 다른 사용자가 쓴 clientOrderId
     */
    public OrderResult place(PlaceOrderCommand cmd) {
        // 같은 멤버의 주문은 이 행을 두고 줄을 선다(SELECT ... FOR UPDATE).
        LeagueMember member = memberRepository.findByLeagueIdAndUserIdForUpdate(cmd.leagueId(), cmd.userId())
                .orElseThrow(() -> new NotLeagueMemberException(cmd.leagueId(), cmd.userId()));

        Optional<Order> existing = orderRepository.findByClientOrderId(cmd.clientOrderId());
        if (existing.isPresent()) {
            if (!existing.get().getUserId().equals(cmd.userId())) {
                throw new ClientOrderIdConflictException(cmd.clientOrderId());
            }
            return OrderResult.from(existing.get());
        }

        teamRepository.findById(cmd.teamId()).orElseThrow(() -> new TeamNotFoundException(cmd.teamId()));
        long price = currentPrice(cmd.teamId());
        Instant now = clock.instant();
        Optional<Holding> holding = holdingRepository.findByLeagueMemberIdAndTeamId(member.getId(), cmd.teamId());
        int heldQty = holding.map(Holding::getQty).orElse(0);

        RejectReason reason = rejectReason(cmd, member, price, heldQty, now);
        if (reason != null) {
            Order rejected = orderRepository.save(Order.rejected(cmd.clientOrderId(), cmd.leagueId(), cmd.userId(),
                    member.getId(), cmd.teamId(), cmd.side(), cmd.qty(), price, reason, now));
            return OrderResult.from(rejected);
        }

        long amount = (long) cmd.qty() * price;
        int qtyAfter;
        if (cmd.side() == OrderSide.BUY) {
            member.withdraw(amount);
            Holding h = holding.orElseGet(() -> Holding.empty(member.getId(), cmd.teamId(), now));
            h.buy(cmd.qty(), price, now);
            holdingRepository.save(h);
            qtyAfter = h.getQty();
        } else {
            member.deposit(amount);
            Holding h = holding.orElseThrow();
            h.sell(cmd.qty(), now);
            if (h.isEmpty()) {
                holdingRepository.delete(h);
            }
            qtyAfter = h.getQty();
        }

        Order filled = orderRepository.save(Order.filled(cmd.clientOrderId(), cmd.leagueId(), cmd.userId(),
                member.getId(), cmd.teamId(), cmd.side(), cmd.qty(), price, member.getCash(), qtyAfter, now));
        return OrderResult.from(filled);
    }

    /** 거절 이유. 없으면 null. 검사 순서: 수량 → 마감 → 기준가 → 잔액·보유. */
    private RejectReason rejectReason(PlaceOrderCommand cmd, LeagueMember member, long price, int heldQty, Instant now) {
        if (cmd.qty() < 1) {
            return RejectReason.INVALID_QTY;
        }
        if (haltService.haltFor(cmd.teamId(), now).halted()) {
            return RejectReason.TRADING_CLOSED;
        }
        if (cmd.expectedPrice() != null && cmd.expectedPrice() != price) {
            return RejectReason.PRICE_CHANGED;
        }
        if (cmd.side() == OrderSide.BUY && member.getCash() < (long) cmd.qty() * price) {
            return RejectReason.INSUFFICIENT_CASH;
        }
        if (cmd.side() == OrderSide.SELL && heldQty < cmd.qty()) {
            return RejectReason.INSUFFICIENT_QTY;
        }
        return null;
    }

    /** 지금 기준가 = 그 구단의 가장 최근 행. 계산하지 않는다. */
    private long currentPrice(Long teamId) {
        List<TeamPrice> latest = priceRepository.findTop2ByTeamIdOrderByIdDesc(teamId);
        if (latest.isEmpty()) {
            throw new PriceNotAvailableException(teamId);
        }
        return latest.get(0).getPrice();
    }
}
