package com.kboexchange.domain.home.service;

import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.home.domain.SeasonState;
import com.kboexchange.domain.home.domain.TodayGamesState;
import com.kboexchange.domain.home.dto.HomeView;
import com.kboexchange.domain.league.domain.League;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.LeagueNotFoundException;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import com.kboexchange.domain.league.dto.LeagueRanking;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.league.service.RankingService;
import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.Team;
import com.kboexchange.domain.market.domain.TeamPrice;
import com.kboexchange.domain.market.repository.GameRepository;
import com.kboexchange.domain.market.repository.TeamPriceRepository;
import com.kboexchange.domain.market.repository.TeamRepository;
import com.kboexchange.domain.order.domain.Holding;
import com.kboexchange.domain.order.repository.HoldingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 홈 화면(docs/screens.md HOME-01, docs/api/home.md '홈 응답') 조회. 저장된 기준가를 읽기만 하고 계산하지 않는다.
 *
 * <ul>
 *   <li>총자산 = 현금 + Σ(보유 수량 × 기준가). 수익률과 순위는 {@link RankingService}와 같은 식이라 LEG-01 과 늘 같다.</li>
 *   <li>오늘 경기 상태는 거래 마감 판정과 같은 규칙(시작 시각, 정산 여부)으로 본다. 취소 경기는 세지 않는다.</li>
 *   <li>'어제 정산'은 정산 기록(5단계)이 생기면 채운다. 지금은 null.</li>
 *   <li>시즌 상태는 임시 기준(올해 경기 있음 → IN_SEASON). 시즌 구분이 정해지면 바꾼다.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class HomeQueryService {

    private final LeagueRepository leagueRepository;
    private final LeagueMemberRepository memberRepository;
    private final HoldingRepository holdingRepository;
    private final TeamRepository teamRepository;
    private final TeamPriceRepository priceRepository;
    private final GameRepository gameRepository;
    private final RankingService rankingService;
    private final Clock clock;

    public HomeQueryService(LeagueRepository leagueRepository,
                            LeagueMemberRepository memberRepository,
                            HoldingRepository holdingRepository,
                            TeamRepository teamRepository,
                            TeamPriceRepository priceRepository,
                            GameRepository gameRepository,
                            RankingService rankingService,
                            Clock clock) {
        this.leagueRepository = leagueRepository;
        this.memberRepository = memberRepository;
        this.holdingRepository = holdingRepository;
        this.teamRepository = teamRepository;
        this.priceRepository = priceRepository;
        this.gameRepository = gameRepository;
        this.rankingService = rankingService;
        this.clock = clock;
    }

    /** GET /api/home?leagueId=. 멤버만 볼 수 있다. */
    public HomeView home(Long userId, Long leagueId) {
        Instant now = clock.instant();
        LocalDate today = KoreaTime.dateOf(now);
        League league = leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
        LeagueMember me = memberRepository.findByLeagueIdAndUserId(leagueId, userId)
                .orElseThrow(() -> new NotLeagueMemberException(leagueId, userId));

        Map<Long, Team> teams = teamRepository.findAll().stream()
                .collect(Collectors.toMap(Team::getId, Function.identity()));
        List<Holding> myHoldings = holdingRepository.findByLeagueMemberId(me.getId()).stream()
                .filter(h -> h.getQty() > 0)
                .toList();

        return new HomeView(now,
                new HomeView.LeagueInfo(league.getId(), league.getName(), rankingService.activeMemberCount(leagueId)),
                assets(me, league),
                todayGames(today, now, teams, myHoldings),
                holdings(myHoldings, teams),
                null,
                seasonState(today),
                null);
    }

    // ---- 내부 ----

    private HomeView.Assets assets(LeagueMember me, League league) {
        RankingService.Valuation valuation = rankingService.valuationOf(me);
        LeagueRanking ranking = rankingService.rankingOf(league);
        LeagueRanking.Row myRow = ranking.rowOf(me.getUserId())
                .orElseThrow(() -> new IllegalStateException("순위표에 내 행이 없습니다: userId=" + me.getUserId()));
        return new HomeView.Assets(me.getCash(), valuation.holdingsValue(), valuation.totalAssets(),
                me.getInitialCash(), valuation.returnPct(), myRow.rank(), ranking.basis(), ranking.asOf());
    }

    private HomeView.TodayGames todayGames(LocalDate today, Instant now, Map<Long, Team> teams, List<Holding> myHoldings) {
        List<Game> games = gameRepository.findByGameDateOrderByStartsAtAscIdAsc(today);
        Set<Long> myTeams = myHoldings.stream().map(Holding::getTeamId).collect(Collectors.toSet());

        List<HomeView.Game> rows = games.stream()
                .map(g -> new HomeView.Game(g.getId(), g.getStartsAt(),
                        g.getHomeTeamId(), shortNameOf(teams, g.getHomeTeamId()),
                        g.getAwayTeamId(), shortNameOf(teams, g.getAwayTeamId()),
                        g.getStatus(), myTeams.contains(g.getHomeTeamId()), myTeams.contains(g.getAwayTeamId())))
                .toList();

        List<Game> active = games.stream().filter(g -> !g.isCanceled()).toList();
        Instant firstStartsAt = active.stream().map(Game::getStartsAt).min(Comparator.naturalOrder()).orElse(null);
        return new HomeView.TodayGames(today, judge(active, now), firstStartsAt, rows);
    }

    /** 오늘 경기 상태. 거래 마감 판정(TradingHaltService)과 같은 질문으로 본다. */
    static TodayGamesState judge(List<Game> active, Instant now) {
        if (active.isEmpty()) {
            return TodayGamesState.NO_GAME;
        }
        if (active.stream().noneMatch(g -> g.hasStarted(now))) {
            return TodayGamesState.BEFORE_FIRST;
        }
        List<Game> pending = active.stream().filter(Game::awaitsSettlement).toList();
        if (pending.isEmpty()) {
            return TodayGamesState.DONE;
        }
        // 아직 시작하지 않은 경기(더블헤더 둘째 경기 등)나 진행 중인 경기가 있으면 경기 중, 끝난 경기만 남았으면 정산 대기.
        boolean anyUnfinished = pending.stream().anyMatch(g -> g.getStatus() != GameStatus.FINAL);
        return anyUnfinished ? TodayGamesState.IN_PROGRESS : TodayGamesState.SETTLING;
    }

    private List<HomeView.HoldingRow> holdings(List<Holding> myHoldings, Map<Long, Team> teams) {
        List<HomeView.HoldingRow> rows = new ArrayList<>();
        for (Holding h : myHoldings) {
            List<TeamPrice> latest = priceRepository.findTop2ByTeamIdOrderByIdDesc(h.getTeamId());
            long price = latest.isEmpty() ? 0 : latest.get(0).getPrice();
            BigDecimal changePct = latest.isEmpty() ? BigDecimal.ZERO : latest.get(0).getChangePct();
            long changeAmount = latest.size() < 2 ? 0 : latest.get(0).getPrice() - latest.get(1).getPrice();
            rows.add(new HomeView.HoldingRow(h.getTeamId(), shortNameOf(teams, h.getTeamId()), h.getQty(), price,
                    (long) h.getQty() * price, changePct, changeAmount));
        }
        rows.sort(Comparator.comparingLong(HomeView.HoldingRow::valuation).reversed()
                .thenComparing(HomeView.HoldingRow::teamId));
        return rows;
    }

    /** 임시 기준: 올해 경기가 하나라도 있으면 시즌 중. 시즌 구분이 정해지면 바꾼다(결정 필요). */
    private SeasonState seasonState(LocalDate today) {
        return gameRepository.existsBySeasonYear(today.getYear()) ? SeasonState.IN_SEASON : SeasonState.PRE_SEASON;
    }

    private static String shortNameOf(Map<Long, Team> teams, Long teamId) {
        Team team = teams.get(teamId);
        return team == null ? "?" : team.getShortName();
    }
}
