package com.kboexchange.api.league.controller;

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

    /**
     * 7단계에서 서버 사용 기록 {@code @TrackUsage("ranking_view")}를 여기 붙인다(docs/screens.md LEG-01 로그).
     */
    @GetMapping("/api/leagues/{leagueId}/ranking")
    public RankingResponse ranking(@AuthenticationPrincipal AuthenticatedUser user, @PathVariable Long leagueId) {
        return RankingResponse.from(rankingService.ranking(user.userId(), leagueId));
    }
}
