package com.kboexchange.api.market.dto;

import com.kboexchange.domain.market.dto.TeamRowView;

import java.math.BigDecimal;
import java.time.Instant;

/** MKT-01 구단 한 행. GET /api/teams 의 teams[] 와 GET /api/teams/{id} 의 team 이 같은 모양(docs/api/market.md). */
public record TeamRowResponse(Long teamId,
                              String code,
                              String name,
                              String shortName,
                              long price,
                              BigDecimal changePct,
                              long changeAmount,
                              TodayGame todayGame,
                              boolean tradingHalted,
                              String haltReason,
                              Integer myQty) {

    public record TodayGame(Long gameId, Instant startsAt, String opponentShortName, boolean isHome, String status) {
    }

    public static TeamRowResponse from(TeamRowView v) {
        TodayGame today = v.todayGame() == null ? null
                : new TodayGame(v.todayGame().gameId(), v.todayGame().startsAt(), v.todayGame().opponentShortName(),
                v.todayGame().isHome(), v.todayGame().status().name());
        return new TeamRowResponse(v.teamId(), v.code(), v.name(), v.shortName(), v.price(), v.changePct(),
                v.changeAmount(), today, v.tradingHalted(), v.haltReason() == null ? null : v.haltReason().name(),
                v.myQty());
    }
}
