package com.kboexchange.api.league.dto;

import com.kboexchange.domain.league.dto.InvitePreviewView;

/** GET /api/invites/{code} 응답. 로그인 없이도 볼 수 있어 리그 이름과 인원만 담는다. */
public record InvitePreviewResponse(String leagueName,
                                    long memberCount,
                                    int maxMembers,
                                    boolean full,
                                    String inviterNickname,
                                    boolean alreadyMember) {

    public static InvitePreviewResponse from(InvitePreviewView view) {
        return new InvitePreviewResponse(view.leagueName(), view.memberCount(), view.maxMembers(), view.full(),
                view.inviterNickname(), view.alreadyMember());
    }
}
