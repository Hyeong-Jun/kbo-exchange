package com.kboexchange.api.market.controller;

import com.kboexchange.analytics.usage.domain.TrackUsage;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.market.dto.TeamDetailResponse;
import com.kboexchange.api.market.dto.TeamsResponse;
import com.kboexchange.domain.market.service.MarketQueryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/** /api/teams — 시세 목록(MKT-01)과 구단 상세(MKT-02). docs/api/market.md. 모두 로그인 필요. */
@RestController
@RequestMapping("/api/teams")
public class TeamController {

    private final MarketQueryService marketQueryService;

    public TeamController(MarketQueryService marketQueryService) {
        this.marketQueryService = marketQueryService;
    }

    /** leagueId 를 주면 내 보유 수량(myQty)을 함께 준다. 없으면 가격만. */
    @GetMapping
    public TeamsResponse teams(@AuthenticationPrincipal AuthenticatedUser user,
                               @RequestParam(required = false) Long leagueId) {
        return TeamsResponse.from(marketQueryService.teams(user.userId(), Optional.ofNullable(leagueId)));
    }

    /**
     * 구단 상세. leagueId 는 필수(내 보유·현금이 들어간다).
     * 서버 사용 기록 team_view(docs/api/analytics.md '이벤트 사전'). from 은 어디서 왔는지(list, ranking, home)이고
     * 없거나 모르는 값이면 속성에서 뺀다. 화면 응답에는 쓰지 않는다.
     */
    @GetMapping("/{teamId}")
    @TrackUsage(value = "team_view", props = {
            @TrackUsage.Prop(name = "team_code", value = "#result.team().code()"),
            @TrackUsage.Prop(name = "from", value = "#from")})
    public TeamDetailResponse teamDetail(@AuthenticationPrincipal AuthenticatedUser user,
                                         @PathVariable Long teamId,
                                         @RequestParam Long leagueId,
                                         @RequestParam(required = false) String from) {
        return TeamDetailResponse.from(marketQueryService.teamDetail(user.userId(), teamId, leagueId));
    }
}
