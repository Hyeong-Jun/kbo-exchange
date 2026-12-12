package com.kboexchange.analytics.metric.domain;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

/**
 * 관리자 화면 기간(ADM-01 ②). 바뀌는 것은 퍼널과 리텐션의 대상 가입자(가입 주 범위)뿐이다.
 * 가입 주는 한국 시간 월요일에 시작하고, 끝은 어제를 포함해 다 지난 마지막 주의 일요일이다.
 */
public enum MetricRange {
    FOUR_WEEKS("4w", 4),
    TWELVE_WEEKS("12w", 12),
    /** 시즌 전체 = 올해 1월 1일(KST)부터 */
    SEASON("season", 0);

    private final String code;
    private final int weeks;

    MetricRange(String code, int weeks) {
        this.code = code;
        this.weeks = weeks;
    }

    public String code() {
        return code;
    }

    /** 4w, 12w, season. 없으면 4w, 모르는 값이면 null. */
    public static MetricRange fromCode(String code) {
        if (code == null || code.isBlank()) {
            return FOUR_WEEKS;
        }
        for (MetricRange r : values()) {
            if (r.code.equals(code)) {
                return r;
            }
        }
        return null;
    }

    /** 가입 주 범위의 끝: 어제 이전(어제 포함)의 마지막 일요일. */
    public static LocalDate cohortTo(LocalDate today) {
        return today.minusDays(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY));
    }

    /** 가입 주 범위의 시작(월요일. 시즌 전체는 1월 1일). */
    public LocalDate cohortFrom(LocalDate today) {
        LocalDate to = cohortTo(today);
        if (this == SEASON) {
            return LocalDate.of(today.getYear(), 1, 1);
        }
        return to.minusWeeks(weeks).plusDays(1);
    }
}
