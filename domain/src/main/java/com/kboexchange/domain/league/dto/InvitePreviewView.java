package com.kboexchange.domain.league.dto;

/**
 * 초대 코드 미리보기(GET /api/invites/{code}). 로그인 없이도 볼 수 있어 리그 이름과 인원만 담는다.
 *
 * @param inviterNickname 초대한 사람 닉네임. 아직 없으면 null
 * @param alreadyMember   보는 사람이 이미 멤버인지. 로그인하지 않았으면 false
 */
public record InvitePreviewView(String leagueName,
                                long memberCount,
                                int maxMembers,
                                boolean full,
                                String inviterNickname,
                                boolean alreadyMember) {
}
