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
import com.kboexchange.domain.market.domain.GameType;
import com.kboexchange.domain.market.domain.PostseasonRound;
import com.kboexchange.domain.market.domain.Team;
import com.kboexchange.domain.market.domain.TeamPrice;
import com.kboexchange.domain.market.repository.GameRepository;
import com.kboexchange.domain.market.repository.TeamPriceRepository;
import com.kboexchange.domain.market.repository.TeamRepository;
import com.kboexchange.domain.market.service.MarketProperties;
import com.kboexchange.domain.order.domain.Holding;
import com.kboexchange.domain.order.repository.HoldingRepository;
import com.kboexchange.domain.season.domain.Season;
import com.kboexchange.domain.season.repository.SeasonRepository;
import com.kboexchange.domain.settlement.domain.MemberSettlement;
import com.kboexchange.domain.settlement.repository.GameSettlementRepository;
import com.kboexchange.domain.settlement.repository.MemberSettlementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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
 *   <li>'어제 정산'은 올해 가장 최근 정산일의 내 정산 내역 합계다(docs/api/settlement.md '읽기 쪽 바뀌는 것').</li>
 *   <li>시즌 상태는 docs/api/settlement.md '시즌 상태' 정의를 따른다.</li>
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
    private final GameSettlementRepository settlementRepository;
    private final MemberSettlementRepository memberSettlementRepository;
    private final MarketProperties marketProperties;
    private final SeasonRepository seasonRepository;
    private final Clock clock;

    public HomeQueryService(LeagueRepository leagueRepository,
                            LeagueMemberRepository memberRepository,
                            HoldingRepository holdingRepository,
                            TeamRepository teamRepository,
                            TeamPriceRepository priceRepository,
                            GameRepository gameRepository,
                            RankingService rankingService,
                            GameSettlementRepository settlementRepository,
                            MemberSettlementRepository memberSettlementRepository,
                            MarketProperties marketProperties,
                            SeasonRepository seasonRepository,
                            Clock clock) {
        this.leagueRepository = leagueRepository;
        this.memberRepository = memberRepository;
        this.holdingRepository = holdingRepository;
        this.teamRepository = teamRepository;
        this.priceRepository = priceRepository;
        this.gameRepository = gameRepository;
        this.rankingService = rankingService;
        this.settlementRepository = settlementRepository;
        this.memberSettlementRepository = memberSettlementRepository;
        this.marketProperties = marketProperties;
        this.seasonRepository = seasonRepository;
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

        SeasonState seasonState = seasonState(today, now);
        return new HomeView(now,
                new HomeView.LeagueInfo(league.getId(), league.getName(), rankingService.activeMemberCount(leagueId)),
                assets(me, league),
                todayGames(today, now, teams, myHoldings),
                holdings(myHoldings, teams),
                lastSettlement(me, today, now),
                seasonState,
                daysToOpening(seasonState, today));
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
            // 개막가 행은 지난 시즌 마지막 값과 비교하지 않는다(시즌 초기화 뒤 등락 0).
            long changeAmount = latest.size() < 2 || latest.get(0).isOpeningPrice()
                    ? 0 : latest.get(0).getPrice() - latest.get(1).getPrice();
            rows.add(new HomeView.HoldingRow(h.getTeamId(), shortNameOf(teams, h.getTeamId()), h.getQty(), price,
                    (long) h.getQty() * price, changePct, changeAmount));
        }
        rows.sort(Comparator.comparingLong(HomeView.HoldingRow::valuation).reversed()
                .thenComparing(HomeView.HoldingRow::teamId));
        return rows;
    }

    /**
     * 올해 가장 최근 정산일의 내 정산 합계(HOME-01 ⑤). 올해 정산이 없으면 null.
     * state: 그날 경기 중 지연이 있으면 DELAYED, 미정산·미취소·비중단 경기가 있으면 IN_PROGRESS, 아니면 DONE.
     */
    private HomeView.LastSettlement lastSettlement(LeagueMember me, LocalDate today, Instant now) {
        LocalDate seasonStart = LocalDate.of(today.getYear(), 1, 1);
        LocalDate seasonEnd = LocalDate.of(today.getYear(), 12, 31);
        LocalDate kstDate = settlementRepository.findLatestKstDateBetween(seasonStart, seasonEnd).orElse(null);
        if (kstDate == null) {
            return null;
        }
        long priceChange = 0;
        long dividend = 0;
        for (MemberSettlement line : memberSettlementRepository.findByMemberAndKstDate(me.getId(), kstDate)) {
            priceChange += line.getPriceChangeAmount();
            dividend += line.getDividendAmount();
        }
        List<Game> games = gameRepository.findByGameDateOrderByStartsAtAscIdAsc(kstDate);
        String state;
        if (games.stream().anyMatch(g -> g.isSettlementDelayed(now, marketProperties.settlementDelayAllowance()))) {
            state = "DELAYED";
        } else if (games.stream().anyMatch(g -> g.awaitsSettlement() && !g.isSuspended())) {
            state = "IN_PROGRESS";
        } else {
            state = "DONE";
        }
        return new HomeView.LastSettlement(kstDate, priceChange, dividend, priceChange + dividend, state);
    }

    /**
     * 시즌 상태(docs/api/settlement.md '시즌 상태'). 올해 정규시즌 경기가 시작 전이면 PRE_SEASON,
     * 올해 한국시리즈에서 4승한 구단이 있으면 OFF_SEASON, 그 밖에는 IN_SEASON.
     */
    SeasonState seasonState(LocalDate today, Instant now) {
        int year = today.getYear();
        if (!gameRepository.existsBySeasonYearAndGameTypeAndStartsAtLessThanEqual(year, GameType.REGULAR, now)) {
            return SeasonState.PRE_SEASON;
        }
        Map<Long, Integer> wins = new HashMap<>();
        for (Game g : gameRepository.findBySeasonYearAndPostseasonRoundAndSettledAtIsNotNull(year,
                PostseasonRound.KOREAN_SERIES)) {
            if (g.getHomeScore() == null || g.getAwayScore() == null || g.getHomeScore().equals(g.getAwayScore())) {
                continue;
            }
            Long winner = g.getHomeScore() > g.getAwayScore() ? g.getHomeTeamId() : g.getAwayTeamId();
            wins.merge(winner, 1, Integer::sum);
        }
        boolean seriesOver = wins.values().stream().anyMatch(w -> w >= 4);
        return seriesOver ? SeasonState.OFF_SEASON : SeasonState.IN_SEASON;
    }

    /** PRE_SEASON 이고 올해 정규시즌 개막일(tb_seasons.opening_date)이 오늘 뒤면 그날까지 남은 날. 아니면 null. */
    private Integer daysToOpening(SeasonState state, LocalDate today) {
        if (state != SeasonState.PRE_SEASON) {
            return null;
        }
        return seasonRepository.findById(today.getYear())
                .flatMap(Season::getOpeningDate)
                .filter(d -> d.isAfter(today))
                .map(d -> (int) ChronoUnit.DAYS.between(today, d))
                .orElse(null);
    }

    private static String shortNameOf(Map<Long, Team> teams, Long teamId) {
        Team team = teams.get(teamId);
        return team == null ? "?" : team.getShortName();
    }
}
