package com.kboexchange.api.admin.dto;

import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.settlement.dto.ManualResultOutcome;

/**
 * 수동 정산 응답. 취소면 settled=false 이고 가격·배당은 null.
 *
 * @param homePrice        정산 뒤 홈 구단 기준가
 * @param awayPrice        정산 뒤 원정 구단 기준가
 * @param dividendPerShare 이긴 구단 주당 배당. 무승부면 0
 */
public record GameResultResponse(Long gameId,
                                 GameStatus status,
                                 boolean settled,
                                 Long homePrice,
                                 Long awayPrice,
                                 Long dividendPerShare) {

    public static GameResultResponse from(ManualResultOutcome outcome) {
        return new GameResultResponse(outcome.gameId(), outcome.status(), outcome.settled(), outcome.homePrice(),
                outcome.awayPrice(), outcome.dividendPerShare());
    }
}
