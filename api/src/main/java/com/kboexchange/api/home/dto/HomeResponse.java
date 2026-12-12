package com.kboexchange.api.home.dto;

import com.kboexchange.domain.home.dto.HomeView;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * GET /api/home 응답(docs/api/home.md '홈 응답'). 시각은 UTC ISO, 날짜는 YYYY-MM-DD.
 * lastSettlement 는 올해 정산이 없으면 null, daysToOpening 은 개막 전이고 개막일이 정해졌을 때만 값이 있다.
 */
public record HomeResponse(Instant serverTime,
                           League league,
                           Assets assets,
                           TodayGames todayGames,
                           List<Holding> holdings,
                           LastSettlement lastSettlement,
                           String seasonState,
                           Integer daysToOpening) {

    public record League(Long leagueId, String name, long memberCount) {
    }

    public record Assets(long cash,
                         long holdingsValue,
                         long totalAssets,
                         long initialCash,
                         BigDecimal returnPct,
                         int rank,
                         String rankBasis,
                         LocalDate rankAsOf) {
    }

    public record TodayGames(LocalDate kstDate, String state, Instant firstStartsAt, List<Game> games) {
    }

    public record Game(Long gameId,
                       Instant startsAt,
                       Long homeTeamId,
                       String homeShortName,
                       Long awayTeamId,
                       String awayShortName,
                       String status,
                       boolean iHoldHome,
                       boolean iHoldAway) {
    }

    public record Holding(Long teamId,
                          String shortName,
                          int qty,
                          long price,
                          long valuation,
                          BigDecimal changePct,
                          long changeAmount) {
    }

    public record LastSettlement(LocalDate kstDate, long priceChange, long dividend, long total, String state) {
    }

    public static HomeResponse from(HomeView v) {
        HomeView.Assets a = v.assets();
        HomeView.TodayGames t = v.todayGames();
        return new HomeResponse(
                v.serverTime(),
                new League(v.league().leagueId(), v.league().name(), v.league().memberCount()),
                new Assets(a.cash(), a.holdingsValue(), a.totalAssets(), a.initialCash(), a.returnPct(), a.rank(),
                        a.rankBasis().name(), a.rankAsOf()),
                new TodayGames(t.kstDate(), t.state().name(), t.firstStartsAt(), t.games().stream()
                        .map(g -> new Game(g.gameId(), g.startsAt(), g.homeTeamId(), g.homeShortName(), g.awayTeamId(),
                                g.awayShortName(), g.status().name(), g.iHoldHome(), g.iHoldAway()))
                        .toList()),
                v.holdings().stream()
                        .map(h -> new Holding(h.teamId(), h.shortName(), h.qty(), h.price(), h.valuation(),
                                h.changePct(), h.changeAmount()))
                        .toList(),
                v.lastSettlement() == null ? null
                        : new LastSettlement(v.lastSettlement().kstDate(), v.lastSettlement().priceChange(),
                        v.lastSettlement().dividend(), v.lastSettlement().total(), v.lastSettlement().state()),
                v.seasonState().name(),
                v.daysToOpening());
    }
}
