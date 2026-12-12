package com.kboexchange.domain.settlement.domain;

import java.time.LocalDate;

/**
 * 도메인 이벤트: 경기 하나의 정산이 커밋됐다. 그날 경기가 다 끝났으면 순위 스냅샷을 찍는다.
 * 정산 결과 푸시는 발송 방법이 정해지면 이 이벤트에 붙인다.
 *
 * @param kstDate 정산한 경기의 경기일(한국 날짜)
 */
public record GameSettled(Long gameId, LocalDate kstDate) {
}
