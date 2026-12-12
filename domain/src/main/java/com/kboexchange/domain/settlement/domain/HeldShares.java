package com.kboexchange.domain.settlement.domain;

/**
 * 정산 시각에 한 멤버가 한 구단을 들고 있던 수량. 정산 애그리거트가 멤버별 내역을 만드는 재료다.
 *
 * @param qty 1 이상
 */
public record HeldShares(Long leagueId, Long leagueMemberId, Long userId, Long teamId, int qty) {

    public HeldShares {
        if (qty < 1) {
            throw new IllegalArgumentException("보유 수량은 1 이상이어야 합니다: " + qty);
        }
    }
}
