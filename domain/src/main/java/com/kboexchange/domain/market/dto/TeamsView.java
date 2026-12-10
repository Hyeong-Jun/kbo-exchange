package com.kboexchange.domain.market.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 시세 목록(GET /api/teams).
 *
 * @param serverTime 서버 시각(UTC). 화면 타이머의 기준
 * @param priceAsOf  마지막으로 정산된 경기일(한국 날짜). 정산이 한 번도 없으면 null
 */
public record TeamsView(Instant serverTime, LocalDate priceAsOf, List<TeamRowView> teams) {
}
