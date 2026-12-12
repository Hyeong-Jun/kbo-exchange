package com.kboexchange.analytics.metric.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 작은 표본 규칙(docs/analytics-design.md '작은 표본 규칙'). */
class SmallSampleTest {

    @Test
    @DisplayName("분모 10명 미만은 'n/d명', 10명 이상은 정수 %, 분모 0 은 '—'")
    void display() {
        assertThat(SmallSample.display(3, 7)).isEqualTo("3/7명");
        assertThat(SmallSample.display(9, 9)).isEqualTo("9/9명");
        assertThat(SmallSample.display(4, 10)).isEqualTo("40%");
        assertThat(SmallSample.display(1, 3)).isEqualTo("1/3명");
        assertThat(SmallSample.display(2, 30)).isEqualTo("7%"); // 6.67 → 7
        assertThat(SmallSample.display(0, 0)).isEqualTo("—");
    }

    @Test
    @DisplayName("비율은 소수 첫째 자리 반올림, 분모 0 이면 null")
    void pct() {
        assertThat(SmallSample.pct(1, 3)).isEqualTo(33.3);
        assertThat(SmallSample.pct(2, 3)).isEqualTo(66.7);
        assertThat(SmallSample.pct(1, 0)).isNull();
    }

    @Test
    @DisplayName("전주 대비는 3명 이상 차이일 때만 UP/DOWN, 비교 값이 없으면 null")
    void trendAndDiff() {
        assertThat(SmallSample.trend(10, 7L)).isEqualTo("UP");
        assertThat(SmallSample.trend(10, 8L)).isEqualTo("SIMILAR");
        assertThat(SmallSample.trend(5, 8L)).isEqualTo("DOWN");
        assertThat(SmallSample.trend(5, null)).isNull();
        assertThat(SmallSample.diffLabel(7, 4)).isEqualTo("+3명");
        assertThat(SmallSample.diffLabel(4, 8)).isEqualTo("\u22124명");
        assertThat(SmallSample.diffLabel(4, 6)).isEqualTo("비슷");
    }

    @Test
    @DisplayName("리텐션 색: 60% 이상 HIGH, 50~59.9% MID, 그 아래 LOW")
    void level() {
        assertThat(SmallSample.level(60.0)).isEqualTo("HIGH");
        assertThat(SmallSample.level(59.9)).isEqualTo("MID");
        assertThat(SmallSample.level(50.0)).isEqualTo("MID");
        assertThat(SmallSample.level(49.9)).isEqualTo("LOW");
        assertThat(SmallSample.level(null)).isNull();
    }
}
