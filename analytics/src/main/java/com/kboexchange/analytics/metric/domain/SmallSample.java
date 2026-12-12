package com.kboexchange.analytics.metric.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 작은 표본 규칙(docs/analytics-design.md '작은 표본 규칙', ADM-01 ③⑦⑧). 서버가 적용해 display·trend 로 내려 준다.
 *
 * <ul>
 *   <li>분모가 10명 미만이면 비율 대신 "3/7명"</li>
 *   <li>5명 미만인 주 코호트는 월로 합치고, 합쳐도 5명 미만이면 숨긴다</li>
 *   <li>전주 대비는 차이가 3명 이상일 때만 UP/DOWN, 아니면 SIMILAR('비슷')</li>
 * </ul>
 */
public final class SmallSample {

    /** 이 인원 미만이면 비율 대신 인원으로 보여 준다. */
    public static final int SHOW_COUNT_BELOW = 10;
    /** 이 인원 미만인 주 코호트는 월로 합친다. 합쳐도 미만이면 숨긴다. */
    public static final int MERGE_COHORT_BELOW = 5;
    /** 전주 대비를 표시하는 최소 차이(명). */
    public static final int TREND_MIN_DIFF = 3;
    /** 아직 다 지나지 않았거나 분모가 0 인 칸. */
    public static final String NOT_YET = "—";

    public static final String UP = "UP";
    public static final String DOWN = "DOWN";
    public static final String SIMILAR = "SIMILAR";

    private SmallSample() {
    }

    /** 비율(%), 소수 첫째 자리 반올림. 분모가 0 이면 null. */
    public static Double pct(long numerator, long denominator) {
        if (denominator <= 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator * 100L)
                .divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP)
                .doubleValue();
    }

    /** 화면에 쓸 값: 분모 0 이면 "—", 10명 미만이면 "3/7명", 아니면 "43%"(정수 반올림). */
    public static String display(long numerator, long denominator) {
        if (denominator <= 0) {
            return NOT_YET;
        }
        if (denominator < SHOW_COUNT_BELOW) {
            return numerator + "/" + denominator + "명";
        }
        long rounded = BigDecimal.valueOf(numerator * 100L)
                .divide(BigDecimal.valueOf(denominator), 0, RoundingMode.HALF_UP)
                .longValue();
        return rounded + "%";
    }

    /** 인원 차이로 본 추세. previous 가 없으면 null. */
    public static String trend(long current, Long previous) {
        if (previous == null) {
            return null;
        }
        long diff = current - previous;
        if (diff >= TREND_MIN_DIFF) {
            return UP;
        }
        if (diff <= -TREND_MIN_DIFF) {
            return DOWN;
        }
        return SIMILAR;
    }

    /** 기능 사용률 괄호: "+3명", "−4명"(U+2212), 3명 미만 차이는 "비슷". */
    public static String diffLabel(long current, long previous) {
        long diff = current - previous;
        if (diff >= TREND_MIN_DIFF) {
            return "+" + diff + "명";
        }
        if (diff <= -TREND_MIN_DIFF) {
            return "−" + (-diff) + "명";
        }
        return "비슷";
    }

    /** 리텐션 셀 색 단계: 60% 이상 HIGH, 50~59% MID, 50% 미만 LOW. 비율이 없으면 null. */
    public static String level(Double pct) {
        if (pct == null) {
            return null;
        }
        if (pct >= 60.0) {
            return "HIGH";
        }
        if (pct >= 50.0) {
            return "MID";
        }
        return "LOW";
    }
}
