package com.kboexchange.api.market.dto;

import com.kboexchange.domain.market.dto.TeamsView;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** GET /api/teams 응답. serverTime 은 화면 타이머의 기준, priceAsOf 는 마지막 정산 경기일(없으면 null). */
public record TeamsResponse(Instant serverTime, LocalDate priceAsOf, List<TeamRowResponse> teams) {

    public static TeamsResponse from(TeamsView view) {
        return new TeamsResponse(view.serverTime(), view.priceAsOf(),
                view.teams().stream().map(TeamRowResponse::from).toList());
    }
}
