package com.kboexchange.domain.market.dto;

import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.HaltReason;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * 시세 목록(MKT-01)의 구단 한 행. 구단 상세의 team 도 같은 모양이다.
 *
 * @param changePct    직전 행 대비 변동률(%). 저장된 값
 * @param changeAmount 직전 행 대비 변동(P)
 * @param todayGame    오늘 경기. 없으면 null
 * @param haltReason   거래 정지 이유. 열려 있으면 null
 * @param myQty        내 보유 수량. 리그를 주지 않았으면 null, 보유가 없으면 0
 */
public record TeamRowView(Long teamId,
                          String code,
                          String name,
                          String shortName,
                          long price,
                          BigDecimal changePct,
                          long changeAmount,
                          TodayGame todayGame,
                          boolean tradingHalted,
                          HaltReason haltReason,
                          Integer myQty) {

    /** 오늘 경기 한 줄. 더블헤더면 아직 끝나지 않은 첫 경기. */
    public record TodayGame(Long gameId, Instant startsAt, String opponentShortName, boolean isHome, GameStatus status) {
    }
}
