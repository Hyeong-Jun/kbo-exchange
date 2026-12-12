package com.kboexchange.api.league.controller;

import com.kboexchange.analytics.usage.domain.TrackUsage;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.league.dto.RankingResponse;
import com.kboexchange.domain.league.service.RankingService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/leagues/{leagueId}/ranking — 리그 순위(LEG-01). docs/api/home.md. 멤버만(403 NOT_LEAGUE_MEMBER). */
@RestController
public class RankingController {

    private final RankingService rankingService;

    public RankingController(RankingService rankingService) {
        this.rankingService = rankingService;
    }

    /** 서버 사용 기록 ranking_view(scope = league). docs/api/analytics.md '이벤트 사전'. */
    @GetMapping("/api/leagues/{leagueId}/ranking")
    @TrackUsage(value = "ranking_view", props = @TrackUsage.Prop(name = "scope", value = "'league'"))
    public RankingResponse ranking(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long leagueId) {
        return RankingResponse.from(rankingService.ranking(user.userId(), leagueId));
    }
}
