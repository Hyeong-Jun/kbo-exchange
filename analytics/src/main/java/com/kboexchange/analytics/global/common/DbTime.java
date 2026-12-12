package com.kboexchange.analytics.global.common;

import com.kboexchange.domain.global.KoreaTime;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/**
 * JDBC 로 시각을 주고받을 때 쓴다. DB 의 DATETIME 은 UTC 값이고(CLAUDE.md '시각은 UTC로 저장'),
 * JVM 기본 시간대와 상관없게 LocalDateTime(UTC)으로 바꿔 넘긴다.
 */
public final class DbTime {

    private DbTime() {
    }

    /** 파라미터용. DATETIME(6) 비교에 그대로 쓴다. */
    public static LocalDateTime toDb(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    /** DATETIME(3) 컬럼에 넣을 값. 밀리초 아래를 버려 DB 반올림과 어긋나지 않게 한다. */
    public static LocalDateTime toDbMillis(Instant instant) {
        return instant == null ? null : toDb(instant.truncatedTo(ChronoUnit.MILLIS));
    }

    public static Instant fromDb(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    /** 한국 날짜 00:00 의 UTC 시각(DB 파라미터). */
    public static LocalDateTime kstDayStart(LocalDate kstDay) {
        return toDb(kstDay.atStartOfDay(KoreaTime.KST).toInstant());
    }
}
