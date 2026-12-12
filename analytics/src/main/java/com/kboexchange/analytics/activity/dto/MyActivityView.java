package com.kboexchange.analytics.activity.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * GET /api/me/activity 응답(docs/api/analytics.md '내 활동 API', USR-02).
 * activeDays, longestStreak, topViewedTeam 은 사용 통계가 ON 이 아니면 null(0 과 다르다).
 *
 * @param asOf        일간 요약이 만든 가장 최근 날짜(그 시즌 안). 없으면 null
 * @param seasonState PRE_SEASON, IN_SEASON, OFF_SEASON
 * @param returnPct   그 리그의 마지막 일간 스냅샷 수익률(%). 없으면 null
 * @param rank        그 리그의 마지막 일간 스냅샷 순위. 없으면 null
 */
public record MyActivityView(int season,
                             LocalDate asOf,
                             String seasonState,
                             League league,
                             BigDecimal returnPct,
                             Integer rank,
                             List<SeriesPoint> returnSeries,
                             Trades trades,
                             Dividends dividends,
                             List<BoughtTeam> topBoughtTeams,
                             BestTeam bestTeam,
                             Integer activeDays,
                             Integer longestStreak,
                             ViewedTeam topViewedTeam,
                             String analyticsConsent) {

    public record League(long leagueId, String name, long memberCount) {
    }

    public record SeriesPoint(LocalDate date, BigDecimal returnPct, int rank) {
    }

    public record Trades(long total, long buys, long sells) {
    }

    /** topTeam: 배당을 가장 많이 준 구단. 배당이 0 이면 null. */
    public record Dividends(long total, DividendTeam topTeam) {
    }

    public record DividendTeam(long teamId, String code, String shortName, long amount) {
    }

    public record BoughtTeam(long teamId, String code, String shortName, long buyCount) {
    }

    /** profit = 매도 실현 손익(평균 단가) + 지금 보유 평가 손익 + 배당. returnPct = profit ÷ 그 구단 매수 금액 합계 × 100. */
    public record BestTeam(long teamId, String code, String shortName, long profit, BigDecimal returnPct) {
    }

    public record ViewedTeam(long teamId, String code, String shortName, long views) {
    }
}
