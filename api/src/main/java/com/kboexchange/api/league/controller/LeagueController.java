package com.kboexchange.api.league.controller;

import com.kboexchange.analytics.usage.domain.TrackUsage;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.league.dto.CreateLeagueRequest;
import com.kboexchange.api.league.dto.CreateLeagueResponse;
import com.kboexchange.api.league.dto.InviteCreatedResponse;
import com.kboexchange.api.league.dto.LeagueDetailResponse;
import com.kboexchange.api.league.dto.MyLeaguesResponse;
import com.kboexchange.api.league.service.InviteLinkService;
import com.kboexchange.domain.league.service.LeagueService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** /api/leagues — 리그 만들기, 내 리그 목록, 리그 상세, 초대 만들기(docs/api/league.md). 모두 로그인 필요. */
@RestController
@RequestMapping("/api/leagues")
public class LeagueController {

    private final LeagueService leagueService;
    private final InviteLinkService inviteLinkService;

    public LeagueController(LeagueService leagueService, InviteLinkService inviteLinkService) {
        this.leagueService = leagueService;
        this.inviteLinkService = inviteLinkService;
    }

    @PostMapping
    public ResponseEntity<CreateLeagueResponse> create(@AuthenticationPrincipal AuthenticatedUser user,
                                                       @RequestBody @Valid CreateLeagueRequest body) {
        CreateLeagueResponse response = CreateLeagueResponse.from(leagueService.create(user.userId(), body.name()));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    public MyLeaguesResponse myLeagues(@AuthenticationPrincipal AuthenticatedUser user) {
        return MyLeaguesResponse.from(leagueService.myLeagues(user.userId()));
    }

    /** 서버 사용 기록 league_view(league_id). docs/api/analytics.md '이벤트 사전'. */
    @GetMapping("/{leagueId}")
    @TrackUsage(value = "league_view", props = @TrackUsage.Prop(name = "league_id", value = "#leagueId"))
    public LeagueDetailResponse detail(@AuthenticationPrincipal AuthenticatedUser user,
                                       @PathVariable Long leagueId) {
        return LeagueDetailResponse.from(leagueService.detail(user.userId(), leagueId));
    }

    @PostMapping("/{leagueId}/invites")
    public ResponseEntity<InviteCreatedResponse> createInvite(@AuthenticationPrincipal AuthenticatedUser user,
                                                              @PathVariable Long leagueId) {
        InviteCreatedResponse response = inviteLinkService.toResponse(leagueService.createInvite(user.userId(), leagueId));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
