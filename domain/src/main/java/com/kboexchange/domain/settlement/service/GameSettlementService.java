package com.kboexchange.domain.settlement.service;

import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.domain.GameNotFoundException;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.PriceNotAvailableException;
import com.kboexchange.domain.market.domain.PriceRule;
import com.kboexchange.domain.market.domain.TeamPrice;
import com.kboexchange.domain.market.repository.GameRepository;
import com.kboexchange.domain.market.repository.TeamPriceRepository;
import com.kboexchange.domain.market.repository.TeamRepository;
import com.kboexchange.domain.market.service.PriceRuleService;
import com.kboexchange.domain.order.domain.Holding;
import com.kboexchange.domain.order.repository.HoldingRepository;
import com.kboexchange.domain.settlement.domain.GameSettlement;
import com.kboexchange.domain.settlement.domain.HeldShares;
import com.kboexchange.domain.settlement.domain.PriceChangeCalculator;
import com.kboexchange.domain.settlement.domain.PriceRuleValues;
import com.kboexchange.domain.settlement.domain.SettlementSource;
import com.kboexchange.domain.settlement.repository.GameSettlementRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 정산(docs/api/settlement.md '정산 흐름'). 가격 행, 멤버별 정산 내역, 배당 입금, 경기의 settled_at 이 한 트랜잭션이다.
 *
 * <p>잠금 순서: 경기 행 → 두 구단 행(ID 순) → 보유자 멤버 행(ID 순). 같은 경기를 배치와 운영자가 동시에 정산하면
 * 경기 행에서 줄을 서고 늦은 쪽은 이미 정산된 것을 본다. 같은 구단의 두 경기는 구단 행에서 줄을 서서
 * 같은 '경기 전 기준가'를 두 번 읽지 않는다. 배당 입금은 주문과 같은 멤버 행 잠금을 거친다.
 */
@Service
public class GameSettlementService {

    private static final Logger log = LoggerFactory.getLogger(GameSettlementService.class);

    private final GameRepository gameRepository;
    private final TeamRepository teamRepository;
    private final TeamPriceRepository priceRepository;
    private final HoldingRepository holdingRepository;
    private final LeagueMemberRepository memberRepository;
    private final PriceRuleService priceRuleService;
    private final GameSettlementRepository settlementRepository;
    private final TransactionTemplate transactionTemplate;

    public GameSettlementService(GameRepository gameRepository,
                                 TeamRepository teamRepository,
                                 TeamPriceRepository priceRepository,
                                 HoldingRepository holdingRepository,
                                 LeagueMemberRepository memberRepository,
                                 PriceRuleService priceRuleService,
                                 GameSettlementRepository settlementRepository,
                                 PlatformTransactionManager transactionManager) {
        this.gameRepository = gameRepository;
        this.teamRepository = teamRepository;
        this.priceRepository = priceRepository;
        this.holdingRepository = holdingRepository;
        this.memberRepository = memberRepository;
        this.priceRuleService = priceRuleService;
        this.settlementRepository = settlementRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * 배치 한 번의 결과.
     *
     * @param settledGameIds 이번에 정산한 경기
     * @param skippedGameIds 결과가 이상하거나, 같은 구단의 앞 경기가 아직이라 건너뛴 경기
     */
    public record SettleDueResult(List<Long> settledGameIds, List<Long> skippedGameIds) {
    }

    /**
     * 배치: 종료됐는데 정산되지 않은 경기를 종료 시각 순서로 정산한다. 경기마다 트랜잭션 하나.
     *
     * <ul>
     *   <li>결과가 이상하면(점수 없음, 음수, 홈·원정 같음) 정산하지 않고 WARN 로그만 남긴다. 그러면 지연 알림 →
     *       운영자 수동 정산으로 넘어간다. 틀린 값으로 정산하는 것보다 늦는 쪽을 택한다(정정 절차는 설계에 없다).</li>
     *   <li>순서 보장: 건너뛴 경기의 두 구단은 이번 배치에서 뒤 경기도 정산하지 않는다(더블헤더 1차전이 막히면 2차전도 기다린다).</li>
     * </ul>
     */
    public SettleDueResult settleDue(Instant now) {
        List<Game> finals = gameRepository.findByStatusAndSettledAtIsNullOrderByFinalAtAscIdAsc(GameStatus.FINAL);
        Set<Long> blockedTeams = new HashSet<>();
        List<Long> settled = new ArrayList<>();
        List<Long> skipped = new ArrayList<>();
        for (Game game : finals) {
            if (blockedTeams.contains(game.getHomeTeamId()) || blockedTeams.contains(game.getAwayTeamId())) {
                block(game, blockedTeams, skipped);
                continue;
            }
            Optional<String> problem = GameSettlement.problemOf(game);
            if (problem.isPresent()) {
                log.warn("정산하지 않음(지연 뒤 운영자 수동 정산): gameId={}, 이유={}", game.getId(), problem.get());
                block(game, blockedTeams, skipped);
                continue;
            }
            try {
                Optional<GameSettlement> result = transactionTemplate.execute(
                        status -> settle(game.getId(), SettlementSource.COLLECTOR, null, now));
                if (result != null && result.isPresent()) {
                    settled.add(game.getId());
                }
            } catch (RuntimeException e) {
                log.error("정산 실패, 다음 배치에서 다시 시도: gameId={}", game.getId(), e);
                block(game, blockedTeams, skipped);
            }
        }
        return new SettleDueResult(settled, skipped);
    }

    private static void block(Game game, Set<Long> blockedTeams, List<Long> skipped) {
        blockedTeams.add(game.getHomeTeamId());
        blockedTeams.add(game.getAwayTeamId());
        skipped.add(game.getId());
    }

    /**
     * 경기 하나를 정산한다. 경기 행을 잠그고 다시 확인하므로 배치와 운영자 입력이 겹쳐도 한쪽만 정산된다.
     *
     * @return 정산 결과. 이미 정산돼 있었으면 empty
     * @throws GameNotFoundException                                               없는 경기
     * @throws com.kboexchange.domain.settlement.domain.InvalidGameResultException 정산할 수 없는 결과
     */
    @Transactional
    public Optional<GameSettlement> settle(Long gameId, SettlementSource source, Long adminUserId, Instant now) {
        Game game = gameRepository.findByIdForUpdate(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        if (game.isSettled()) {
            return Optional.empty();
        }
        return Optional.of(settleLocked(game, source, adminUserId, now));
    }

    /**
     * 이미 잠근 경기를 정산한다. 부르는 쪽 트랜잭션 안에서만(운영자 수동 입력이 결과를 넣은 같은 트랜잭션에서 부른다).
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public GameSettlement settleLocked(Game game, SettlementSource source, Long adminUserId, Instant now) {
        Long home = game.getHomeTeamId();
        Long away = game.getAwayTeamId();

        // 잠금 순서: 경기 → 멤버(ID 순) → 구단(ID 순) → 가격 행.
        // 주문은 멤버 행을 잠근 뒤 주문 행(거절 포함)을 넣고, 그 구단 FK 확인이 tb_teams 행에 공유 잠금을 건다.
        // 정산이 구단을 먼저 잠그면 '주문: 멤버 → 구단'과 엇갈려 교착이 난다. 그래서 멤버를 먼저 잠근다.
        // 보유 행은 잠그기 전에 읽어도 된다. 이 두 구단은 경기 시작부터 거래 정지라 보유가 바뀌지 않는다.
        List<Holding> holdings = holdingRepository.findByTeamIdInAndQtyGreaterThan(List.of(home, away), 0);
        Map<Long, LeagueMember> members = lockMembers(holdings);
        teamRepository.lockAll(List.of(home, away));

        PriceRule rule = priceRuleService.ruleFor(game.getGameDate());
        // 경기 전 기준가는 잠금 읽기로 최신 커밋 값을 읽는다(같은 구단 앞 경기 정산이 그사이 커밋됐을 수 있다).
        TeamPrice homeBefore = priceRepository.findTopByTeamIdOrderByIdDesc(home)
                .orElseThrow(() -> new PriceNotAvailableException(home));
        TeamPrice awayBefore = priceRepository.findTopByTeamIdOrderByIdDesc(away)
                .orElseThrow(() -> new PriceNotAvailableException(away));
        List<HeldShares> held = holdings.stream()
                .map(h -> {
                    LeagueMember m = members.get(h.getLeagueMemberId());
                    return new HeldShares(m.getLeagueId(), m.getId(), m.getUserId(), h.getTeamId(), h.getQty());
                })
                .toList();

        GameSettlement settlement = GameSettlement.settle(game, rule.getId(),
                new PriceChangeCalculator(PriceRuleValues.of(rule)), homeBefore.getPrice(), awayBefore.getPrice(), held,
                source, adminUserId, now);

        // 가격 행의 시즌은 경기 전 기준가 행의 시즌을 잇는다(1월 1일 초기화가 시즌을 연다).
        priceRepository.save(TeamPrice.ofGame(home, homeBefore.getSeasonYear(), game.getGameDate(), game.getId(),
                settlement.getHomePriceAfter(), settlement.getHomeChangePct(), now));
        priceRepository.save(TeamPrice.ofGame(away, awayBefore.getSeasonYear(), game.getGameDate(), game.getId(),
                settlement.getAwayPriceAfter(), settlement.getAwayChangePct(), now));
        settlement.dividendsByMember().forEach((memberId, amount) -> members.get(memberId).deposit(amount));
        game.markSettled(now);

        GameSettlement saved = settlementRepository.save(settlement); // GameSettled 이벤트가 여기서 나간다
        log.info("정산: gameId={}, {}:{}, 홈 {}→{}P, 원정 {}→{}P, 주당 배당 {}P, 보유 행 {}개, source={}",
                game.getId(), game.getHomeScore(), game.getAwayScore(), saved.getHomePriceBefore(),
                saved.getHomePriceAfter(), saved.getAwayPriceBefore(), saved.getAwayPriceAfter(),
                saved.getDividendPerShare(), held.size(), source);
        return saved;
    }

    private Map<Long, LeagueMember> lockMembers(List<Holding> holdings) {
        List<Long> memberIds = holdings.stream().map(Holding::getLeagueMemberId).distinct().sorted().toList();
        if (memberIds.isEmpty()) {
            return Map.of();
        }
        return memberRepository.findAllByIdInForUpdate(memberIds).stream()
                .collect(Collectors.toMap(LeagueMember::getId, Function.identity()));
    }
}
