package com.kboexchange.api.home.controller;

import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.home.dto.HomeResponse;
import com.kboexchange.domain.home.service.HomeQueryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/home?leagueId= — 홈(HOME-01). docs/api/home.md. 로그인 필요, 리그 멤버만. leagueId 가 없으면 400. */
@RestController
public class HomeController {

    private final HomeQueryService homeQueryService;

    public HomeController(HomeQueryService homeQueryService) {
        this.homeQueryService = homeQueryService;
    }

    @GetMapping("/api/home")
    public HomeResponse home(@AuthenticationPrincipal AuthenticatedUser user, @RequestParam Long leagueId) {
        return HomeResponse.from(homeQueryService.home(user.userId(), leagueId));
    }
}
