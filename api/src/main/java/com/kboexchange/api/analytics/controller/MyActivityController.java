package com.kboexchange.api.analytics.controller;

import com.kboexchange.analytics.activity.dto.MyActivityView;
import com.kboexchange.analytics.activity.service.MyActivityService;
import com.kboexchange.analytics.usage.domain.TrackUsage;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/me/activity?leagueId=&season= — 내 활동(USR-02, docs/api/analytics.md '내 활동 API').
 * leagueId 필수(멤버가 아니면 403 NOT_LEAGUE_MEMBER), season 은 연도(기본 올해 KST).
 */
@RestController
public class MyActivityController {

    private final MyActivityService myActivityService;

    public MyActivityController(MyActivityService myActivityService) {
        this.myActivityService = myActivityService;
    }

    @GetMapping("/api/me/activity")
    @TrackUsage("my_activity_view")
    public MyActivityView activity(@AuthenticationPrincipal AuthenticatedUser user,
                                   @RequestParam Long leagueId,
                                   @RequestParam(required = false) Integer season) {
        return myActivityService.activity(user.userId(), leagueId, season);
    }
}
