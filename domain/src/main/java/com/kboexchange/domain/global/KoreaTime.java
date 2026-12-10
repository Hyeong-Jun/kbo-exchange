package com.kboexchange.domain.global;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * 시각은 UTC로 저장하고, 날짜(경기일, 집계일)는 한국 시간으로 나눈다(CLAUDE.md '도메인 규칙').
 * 날짜를 나누는 코드는 모두 여기를 거친다.
 */
public final class KoreaTime {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private KoreaTime() {
    }

    /** 주어진 시각이 한국에서 어느 날짜인지. */
    public static LocalDate dateOf(Instant instant) {
        return instant.atZone(KST).toLocalDate();
    }

    /** 주어진 시각이 속한 한국 날짜의 00:00 시각(UTC Instant). '어제까지 탈퇴한 사람' 같은 날짜 경계에 쓴다. */
    public static Instant startOfDay(Instant instant) {
        return dateOf(instant).atStartOfDay(KST).toInstant();
    }

    /** 한국 시간 기준으로 달을 뺀 시각. 보관 기간(예: 로그인 기록 3개월) 계산에 쓴다. */
    public static Instant minusMonths(Instant instant, long months) {
        ZonedDateTime kst = instant.atZone(KST);
        return kst.minusMonths(months).toInstant();
    }
}
