package com.kboexchange.analytics.metric.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class MetricRangeTest {

    @Test
    @DisplayName("범위 코드: 없으면 4w, 모르는 값이면 null")
    void fromCode() {
        assertThat(MetricRange.fromCode(null)).isEqualTo(MetricRange.FOUR_WEEKS);
        assertThat(MetricRange.fromCode("")).isEqualTo(MetricRange.FOUR_WEEKS);
        assertThat(MetricRange.fromCode("12w")).isEqualTo(MetricRange.TWELVE_WEEKS);
        assertThat(MetricRange.fromCode("season")).isEqualTo(MetricRange.SEASON);
        assertThat(MetricRange.fromCode("1y")).isNull();
    }

    @Test
    @DisplayName("코호트 범위는 어제까지의 마지막 일요일에서 끝나고 월요일에 시작한다")
    void cohortRange() {
        LocalDate wednesday = LocalDate.of(2031, 6, 4);
        assertThat(MetricRange.cohortTo(wednesday)).isEqualTo(LocalDate.of(2031, 6, 1));
        assertThat(MetricRange.FOUR_WEEKS.cohortFrom(wednesday)).isEqualTo(LocalDate.of(2031, 5, 5));
        assertThat(MetricRange.TWELVE_WEEKS.cohortFrom(wednesday)).isEqualTo(LocalDate.of(2031, 3, 10));
        assertThat(MetricRange.SEASON.cohortFrom(wednesday)).isEqualTo(LocalDate.of(2031, 1, 1));
        // 월요일이면 어제(일요일)가 끝
        assertThat(MetricRange.cohortTo(LocalDate.of(2031, 6, 2))).isEqualTo(LocalDate.of(2031, 6, 1));
    }
}
