package com.kboexchange.api.league.controller;

import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.league.dto.InvitePreviewResponse;
import com.kboexchange.api.league.dto.JoinLeagueResponse;
import com.kboexchange.domain.league.service.LeagueService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/** /api/invites/{code} — 초대 코드 미리보기(로그인 없이도 가능)와 참여(로그인 필요). */
@RestController
@RequestMapping("/api/invites")
public class InviteController {

    private final LeagueService leagueService;

    public InviteController(LeagueService leagueService) {
        this.leagueService = leagueService;
    }

    /** 로그인하지 않은 사람은 principal 이 없어 user 가 null 이다. 그때 alreadyMember 는 false. */
    @GetMapping("/{code}")
    public InvitePreviewResponse preview(@AuthenticationPrincipal AuthenticatedUser user,
                                         @PathVariable String code) {
        Optional<Long> viewer = Optional.ofNullable(user).map(AuthenticatedUser::userId);
        return InvitePreviewResponse.from(leagueService.preview(code, viewer));
    }

    @PostMapping("/{code}/join")
    public ResponseEntity<JoinLeagueResponse> join(@AuthenticationPrincipal AuthenticatedUser user,
                                                   @PathVariable String code) {
        Long leagueId = leagueService.join(user.userId(), code);
        return ResponseEntity.status(HttpStatus.CREATED).body(new JoinLeagueResponse(leagueId));
    }
}
