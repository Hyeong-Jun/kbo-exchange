package com.kboexchange.domain.market.service;

import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.HaltReason;
import com.kboexchange.domain.market.domain.TradingHalt;
import com.kboexchange.domain.market.repository.GameRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 거래 마감 판정(docs/api/market.md '규칙', docs/screens.md 핵심 규칙 '거래 마감').
 *
 * <p>마감 = 그 구단의 오늘(한국 날짜) 경기 중 시작 시각이 지난 경기가 있고,
 * 오늘 경기 중 정산되지 않은 경기(취소 제외)가 있을 때. 더블헤더는 첫 경기 시작부터 둘째 경기 정산까지 이어진다.
 * 중단(SUSPENDED)된 경기는 날짜와 상관없이 정산될 때까지 마감을 이어 간다.
 * 상태(SCHEDULED→IN_PROGRESS)가 늦게 바뀌어도 시각으로 판단하므로, 수집기가 없어도 시작 시각이면 마감된다.
 */
@Service
@Transactional(readOnly = true)
public class TradingHaltService {

    private final GameRepository gameRepository;
    private final MarketProperties properties;

    public TradingHaltService(GameRepository gameRepository, MarketProperties properties) {
        this.gameRepository = gameRepository;
        this.properties = properties;
    }

    /** 한 구단의 지금 마감 상태. */
    public TradingHalt haltFor(Long teamId, Instant now) {
        List<Game> today = gameRepository.findTeamGamesOn(teamId, KoreaTime.dateOf(now));
        List<Game> suspended = gameRepository.findByStatusAndSettledAtIsNull(GameStatus.SUSPENDED).stream()
                .filter(g -> g.getHomeTeamId().equals(teamId) || g.getAwayTeamId().equals(teamId))
                .toList();
        return judge(today, suspended, now);
    }

    /**
     * 여러 구단의 마감 상태를 한 번에. 시세 목록용(쿼리 두 번).
     *
     * @return teamId → 판정. 오늘 경기가 없는 구단도 OPEN 으로 들어 있다
     */
    public Map<Long, TradingHalt> haltsFor(List<Long> teamIds, Instant now) {
        LocalDate today = KoreaTime.dateOf(now);
        List<Game> todayGames = gameRepository.findByGameDateOrderByStartsAtAscIdAsc(today);
        List<Game> suspended = gameRepository.findByStatusAndSettledAtIsNull(GameStatus.SUSPENDED);
        return teamIds.stream().collect(java.util.stream.Collectors.toMap(
                id -> id,
                id -> judge(gamesOf(todayGames, id), gamesOf(suspended, id), now)));
    }

    /** 오늘 경기 중 화면에 보일 것: 아직 정산 안 된 첫 경기, 모두 끝났으면 마지막 경기. 없으면 null. */
    public Game todayGameFor(List<Game> todayGames) {
        return todayGames.stream()
                .filter(Game::awaitsSettlement)
                .findFirst()
                .orElse(todayGames.isEmpty() ? null : todayGames.get(todayGames.size() - 1));
    }

    private static List<Game> gamesOf(List<Game> games, Long teamId) {
        return games.stream()
                .filter(g -> g.getHomeTeamId().equals(teamId) || g.getAwayTeamId().equals(teamId))
                .toList();
    }

    private TradingHalt judge(List<Game> todayGames, List<Game> suspendedGames, Instant now) {
        boolean anyStarted = todayGames.stream().anyMatch(g -> g.hasStarted(now));
        List<Game> pending = Stream.concat(
                        todayGames.stream().filter(Game::awaitsSettlement),
                        suspendedGames.stream().filter(g -> !todayGames.contains(g)))
                .toList();
        boolean halted = (anyStarted && todayGames.stream().anyMatch(Game::awaitsSettlement)) || !suspendedGames.isEmpty();
        if (!halted) {
            return TradingHalt.OPEN;
        }
        if (pending.stream().anyMatch(g -> g.isSettlementDelayed(now, properties.settlementDelayAllowance()))) {
            return TradingHalt.of(HaltReason.SETTLEMENT_DELAYED);
        }
        // 끝나지 않은 경기(진행 중, 시작 시각이 지난 예정 경기, 중단)가 하나라도 있으면 경기 중으로 본다.
        boolean anyUnfinished = pending.stream().anyMatch(g -> g.getStatus() != GameStatus.FINAL);
        return TradingHalt.of(anyUnfinished ? HaltReason.IN_GAME : HaltReason.SETTLING);
    }
}
