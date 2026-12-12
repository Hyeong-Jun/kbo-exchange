package com.kboexchange.domain.settlement.dto;

import com.kboexchange.domain.market.domain.GameStatus;

/**
 * 운영자 수동 입력 결과. 취소면 가격·배당은 null.
 *
 * @param settled 정산했는지(FINAL). 취소면 false
 */
public record ManualResultOutcome(Long gameId, GameStatus status, boolean settled, Long homePrice, Long awayPrice,
                                  Long dividendPerShare) {
}
