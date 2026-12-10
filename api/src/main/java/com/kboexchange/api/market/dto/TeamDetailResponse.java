package com.kboexchange.api.market.dto;

import com.kboexchange.domain.market.dto.TeamDetailView;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** GET /api/teams/{teamId}?leagueId= 응답(docs/api/market.md, MKT-02 ①~⑤). */
public record TeamDetailResponse(Instant serverTime,
                                 TeamRowResponse team,
                                 LastGame lastGame,
                                 List<SeriesPoint> series,
                                 List<RecentGame> recentGames,
                                 Holding holding,
                                 long cash) {

    public record LastGame(LocalDate gameDate, String opponentShortName, String result, String score,
                           BigDecimal changePct) {
    }

    public record SeriesPoint(LocalDate gameDate, long price) {
    }

    public record RecentGame(LocalDate gameDate, Long gameId, String opponentShortName, String result,
                             BigDecimal changePct, Long dividendPerShare) {
    }

    public record Holding(int qty, long avgBuyPrice, long valuation, BigDecimal returnPct) {
    }

    public static TeamDetailResponse from(TeamDetailView v) {
        LastGame last = v.lastGame() == null ? null
                : new LastGame(v.lastGame().gameDate(), v.lastGame().opponentShortName(),
                v.lastGame().result() == null ? null : v.lastGame().result().name(), v.lastGame().score(),
                v.lastGame().changePct());
        List<SeriesPoint> series = v.series().stream().map(p -> new SeriesPoint(p.gameDate(), p.price())).toList();
        List<RecentGame> recent = v.recentGames().stream()
                .map(g -> new RecentGame(g.gameDate(), g.gameId(), g.opponentShortName(),
                        g.result() == null ? null : g.result().name(), g.changePct(), g.dividendPerShare()))
                .toList();
        Holding holding = v.holding() == null ? null
                : new Holding(v.holding().qty(), v.holding().avgBuyPrice(), v.holding().valuation(),
                v.holding().returnPct());
        return new TeamDetailResponse(v.serverTime(), TeamRowResponse.from(v.team()), last, series, recent, holding,
                v.cash());
    }
}
