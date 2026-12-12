package com.kboexchange.domain.settlement.domain;

import java.time.LocalDate;

/**
 * 도메인 이벤트: 경기가 취소로 바뀌었다(수집기 또는 운영자 입력). 취소로 그날 경기가 다 끝났으면 순위 스냅샷을 찍는다.
 *
 * @param kstDate 경기일(한국 날짜)
 */
public record GameCanceled(Long gameId, LocalDate kstDate) {
}
