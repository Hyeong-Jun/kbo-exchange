package com.kboexchange.api.league.controller;

import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.league.dto.LastLeagueRequest;
import com.kboexchange.domain.league.service.LeagueService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** PUT /api/me/last-league — 마지막으로 본 리그를 기억한다(HOME-01 ①). 204, 멤버가 아닌 리그면 403. */
@RestController
public class LastLeagueController {

    private final LeagueService leagueService;

    public LastLeagueController(LeagueService leagueService) {
        this.leagueService = leagueService;
    }

    @PutMapping("/api/me/last-league")
    public ResponseEntity<Void> rememberLastLeague(@AuthenticationPrincipal AuthenticatedUser user,
                                                   @RequestBody @Valid LastLeagueRequest body) {
        leagueService.rememberLastLeague(user.userId(), body.leagueId());
        return ResponseEntity.noContent().build();
    }
}
