package com.kboexchange.domain.market.service;

import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.domain.GameResult;
import com.kboexchange.domain.market.domain.Team;
import com.kboexchange.domain.market.domain.TeamNotFoundException;
import com.kboexchange.domain.market.domain.TeamPrice;
import com.kboexchange.domain.market.domain.TradingHalt;
import com.kboexchange.domain.market.dto.TeamDetailView;
import com.kboexchange.domain.market.dto.TeamRowView;
import com.kboexchange.domain.market.dto.TeamsView;
import com.kboexchange.domain.market.repository.GameRepository;
import com.kboexchange.domain.market.repository.TeamPriceRepository;
import com.kboexchange.domain.market.repository.TeamRepository;
import com.kboexchange.domain.order.domain.Holding;
import com.kboexchange.domain.order.repository.HoldingRepository;
import com.kboexchange.domain.settlement.domain.GameSettlement;
import com.kboexchange.domain.settlement.repository.GameSettlementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 시세 목록(MKT-01)과 구단 상세(MKT-02) 조회. 저장된 기준가를 읽기만 하고 계산하지 않는다(CLAUDE.md 도메인 규칙).
 * 등락은 가장 최근 행과 직전 행의 차이, 변동률은 최근 행에 저장된 값이다.
 *
 * <p>가격 조회(기준 시각, 시즌 추이, 마지막 경기)는 지금 시즌 행만 쓴다(docs/api/settlement.md '1월 1일 시즌 초기화').
 * 지금 시즌 = 가격 행의 가장 큰 시즌 연도. 초기화가 새 개막가 행을 넣는 순간 바뀐다.
 */
@Service
@Transactional(readOnly = true)
public class MarketQueryService {

    private final TeamRepository teamRepository;
    private final TeamPriceRepository priceRepository;
    private final GameRepository gameRepository;
    private final HoldingRepository holdingRepository;
    private final LeagueMemberRepository memberRepository;
    private final GameSettlementRepository settlementRepository;
    private final TradingHaltService haltService;
    private final MarketProperties properties;
    private final Clock clock;

    public MarketQueryService(TeamRepository teamRepository,
                              TeamPriceRepository priceRepository,
                              GameRepository gameRepository,
                              HoldingRepository holdingRepository,
                              LeagueMemberRepository memberRepository,
                              GameSettlementRepository settlementRepository,
                              TradingHaltService haltService,
                              MarketProperties properties,
                              Clock clock) {
        this.teamRepository = teamRepository;
        this.priceRepository = priceRepository;
        this.gameRepository = gameRepository;
        this.holdingRepository = holdingRepository;
        this.memberRepository = memberRepository;
        this.settlementRepository = settlementRepository;
        this.haltService = haltService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * 10개 구단의 시세 목록.
     *
     * @param leagueId 주면 내 보유 수량을 함께 준다(멤버가 아니면 거절). 없으면 myQty 는 null
     */
    public TeamsView teams(Long userId, Optional<Long> leagueId) {
        Instant now = clock.instant();
        List<Team> teams = teamRepository.findAllByOrderBySortOrderAsc();
        Map<Long, Team> teamsById = teams.stream().collect(Collectors.toMap(Team::getId, Function.identity()));
        Map<Long, Integer> myQty = leagueId.map(id -> holdingsOf(requireMember(id, userId))).orElse(null);

        List<Long> teamIds = teams.stream().map(Team::getId).toList();
        Map<Long, TradingHalt> halts = haltService.haltsFor(teamIds, now);
        List<Game> todayGames = gameRepository.findByGameDateOrderByStartsAtAscIdAsc(KoreaTime.dateOf(now));

        List<TeamRowView> rows = new ArrayList<>();
        for (Team team : teams) {
            List<Game> todayOfTeam = todayGames.stream()
                    .filter(g -> g.getHomeTeamId().equals(team.getId()) || g.getAwayTeamId().equals(team.getId()))
                    .toList();
            rows.add(row(team, teamsById, halts.get(team.getId()), haltService.todayGameFor(todayOfTeam),
                    myQty == null ? null : myQty.getOrDefault(team.getId(), 0)));
        }
        return new TeamsView(now, priceRepository.findLastSettledPriceDate(currentSeason(now)).orElse(null), rows);
    }

    /** 구단 상세. 리그 멤버만 볼 수 있다(내 보유·현금이 들어가므로). */
    public TeamDetailView teamDetail(Long userId, Long teamId, Long leagueId) {
        Instant now = clock.instant();
        Team team = teamRepository.findById(teamId).orElseThrow(() -> new TeamNotFoundException(teamId));
        LeagueMember member = requireMember(leagueId, userId);
        Map<Long, Team> teamsById = teamRepository.findAll().stream()
                .collect(Collectors.toMap(Team::getId, Function.identity()));

        LocalDate today = KoreaTime.dateOf(now);
        List<Game> todayGames = gameRepository.findTeamGamesOn(teamId, today);
        Optional<Holding> holding = holdingRepository.findByLeagueMemberIdAndTeamId(member.getId(), teamId);
        TeamRowView row = row(team, teamsById, haltService.haltFor(teamId, now), haltService.todayGameFor(todayGames),
                holding.map(Holding::getQty).orElse(0));

        int season = currentSeason(now);
        List<TeamPrice> prices = priceRepository.findByTeamIdAndSeasonYearOrderByIdAsc(teamId, season);
        List<TeamDetailView.SeriesPoint> series = prices.stream()
                .map(p -> new TeamDetailView.SeriesPoint(p.getPriceDate(), p.getPrice()))
                .toList();

        return new TeamDetailView(now, row, lastGame(teamId, teamsById, season), series,
                recentGames(teamId, teamsById, today, todayGames), holdingView(holding, row.price()), member.getCash());
    }

    // ---- 내부 ----

    /** 지금 시즌. 가격 행이 하나도 없으면(초기 데이터 전) 올해. */
    private int currentSeason(Instant now) {
        return priceRepository.findCurrentSeasonYear().orElse(KoreaTime.dateOf(now).getYear());
    }

    private TeamRowView row(Team team, Map<Long, Team> teamsById, TradingHalt halt, Game todayGame, Integer myQty) {
        List<TeamPrice> latest = priceRepository.findTop2ByTeamIdOrderByIdDesc(team.getId());
        long price = latest.isEmpty() ? 0 : latest.get(0).getPrice();
        BigDecimal changePct = latest.isEmpty() ? BigDecimal.ZERO : latest.get(0).getChangePct();
        // 개막가 행은 지난 시즌 마지막 값과 비교하지 않는다(시즌 초기화 뒤 등락 0).
        long changeAmount = latest.size() < 2 || latest.get(0).isOpeningPrice()
                ? 0 : latest.get(0).getPrice() - latest.get(1).getPrice();

        TeamRowView.TodayGame today = null;
        if (todayGame != null) {
            Long opponentId = todayGame.opponentOf(team.getId());
            today = new TeamRowView.TodayGame(todayGame.getId(), todayGame.getStartsAt(),
                    shortNameOf(teamsById, opponentId), todayGame.isHomeFor(team.getId()), todayGame.getStatus());
        }
        return new TeamRowView(team.getId(), team.getCode(), team.getName(), team.getShortName(), price, changePct,
                changeAmount, today, halt.halted(), halt.reason(), myQty);
    }

    private TeamDetailView.LastGame lastGame(Long teamId, Map<Long, Team> teamsById, int season) {
        List<Game> decided = gameRepository.findLastDecidedGame(teamId);
        if (decided.isEmpty() || decided.get(0).getSeasonYear() != season) {
            return null; // 새 시즌 개막 전에는 지난 시즌 경기를 보이지 않는다
        }
        Game game = decided.get(0);
        BigDecimal changePct = priceRepository.findByTeamIdAndGameId(teamId, game.getId())
                .map(TeamPrice::getChangePct)
                .orElse(BigDecimal.ZERO);
        return new TeamDetailView.LastGame(game.getGameDate(), shortNameOf(teamsById, game.opponentOf(teamId)),
                game.resultFor(teamId), Optional.ofNullable(game.scoreTextFor(teamId)).orElse(""), changePct);
    }

    /**
     * 최근 N개 날짜의 경기. 경기가 없는 날도 한 줄(docs/screens.md MKT-02 ④).
     * 오늘은 결과가 났을 때만 넣고, 아니면 어제부터 센다. 더블헤더는 그 날짜에 두 줄.
     * 주당 배당은 정산된 경기면 이겼을 때 그 경기의 주당 배당, 지거나 비기면 0, 미정산·취소면 null.
     */
    private List<TeamDetailView.RecentGame> recentGames(Long teamId, Map<Long, Team> teamsById, LocalDate today,
                                                        List<Game> todayGames) {
        boolean todayDecided = !todayGames.isEmpty()
                && todayGames.stream().allMatch(g -> g.isSettled() || g.isCanceled());
        LocalDate end = todayDecided ? today : today.minusDays(1);
        LocalDate start = end.minusDays(properties.recentGameDays() - 1L);

        List<Game> games = gameRepository.findTeamGamesBetween(teamId, start, end);
        Map<Long, TeamPrice> pricesByGame = priceRepository
                .findByTeamIdAndGameIdIn(teamId, games.stream().map(Game::getId).toList())
                .stream()
                .collect(Collectors.toMap(TeamPrice::getGameId, Function.identity()));
        Map<Long, GameSettlement> settlementsByGame = games.isEmpty() ? Map.of() : settlementRepository
                .findByGameIdIn(games.stream().map(Game::getId).toList())
                .stream()
                .collect(Collectors.toMap(GameSettlement::getGameId, Function.identity()));

        List<TeamDetailView.RecentGame> rows = new ArrayList<>();
        for (LocalDate date = end; !date.isBefore(start); date = date.minusDays(1)) {
            LocalDate d = date;
            List<Game> onDate = games.stream().filter(g -> g.getGameDate().equals(d)).toList();
            if (onDate.isEmpty()) {
                rows.add(new TeamDetailView.RecentGame(d, null, null, null, null, null));
                continue;
            }
            for (Game game : onDate) {
                GameResult result = game.resultFor(teamId);
                BigDecimal changePct = Optional.ofNullable(pricesByGame.get(game.getId()))
                        .map(TeamPrice::getChangePct)
                        .orElse(null);
                Long dividendPerShare = Optional.ofNullable(settlementsByGame.get(game.getId()))
                        .map(s -> s.dividendPerShareFor(teamId))
                        .orElse(null);
                rows.add(new TeamDetailView.RecentGame(d, game.getId(), shortNameOf(teamsById, game.opponentOf(teamId)),
                        result, changePct, dividendPerShare));
            }
        }
        return rows;
    }

    private static TeamDetailView.Holding holdingView(Optional<Holding> holding, long price) {
        return holding.filter(h -> h.getQty() > 0).map(h -> {
            long valuation = (long) h.getQty() * price;
            BigDecimal returnPct = h.getAvgBuyPrice() == 0 ? BigDecimal.ZERO
                    : BigDecimal.valueOf(price - h.getAvgBuyPrice())
                    .multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(h.getAvgBuyPrice()), 2, RoundingMode.HALF_UP);
            return new TeamDetailView.Holding(h.getQty(), h.getAvgBuyPrice(), valuation, returnPct);
        }).orElse(null);
    }

    private Map<Long, Integer> holdingsOf(LeagueMember member) {
        return holdingRepository.findByLeagueMemberId(member.getId()).stream()
                .collect(Collectors.toMap(Holding::getTeamId, Holding::getQty));
    }

    private LeagueMember requireMember(Long leagueId, Long userId) {
        return memberRepository.findByLeagueIdAndUserId(leagueId, userId)
                .orElseThrow(() -> new NotLeagueMemberException(leagueId, userId));
    }

    private static String shortNameOf(Map<Long, Team> teamsById, Long teamId) {
        Team team = teamsById.get(teamId);
        return team == null ? "?" : team.getShortName();
    }
}
