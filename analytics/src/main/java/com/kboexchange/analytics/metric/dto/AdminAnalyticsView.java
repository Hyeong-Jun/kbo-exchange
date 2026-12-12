package com.kboexchange.analytics.metric.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * GET /api/admin/analytics 응답(docs/api/analytics.md '관리자 분석 API'). 작은 표본 규칙은 이미 적용한 값이다.
 *
 * @param asOf       일간 요약이 마지막으로 끝난 시각. 한 번도 안 돌았으면 null
 * @param cohortFrom 퍼널·리텐션 대상 가입 주의 시작(월요일. 시즌 전체는 1월 1일)
 * @param cohortTo   대상 가입 주의 끝(일요일)
 * @param warning    수집 이상(ingest.warning 과 같다)
 */
public record AdminAnalyticsView(Instant asOf,
                                 String range,
                                 LocalDate cohortFrom,
                                 LocalDate cohortTo,
                                 boolean warning,
                                 Summary summary,
                                 Funnel funnel,
                                 SignupDropoff signupDropoff,
                                 Ingest ingest,
                                 Retention retention,
                                 List<FeatureUsage> featureUsage,
                                 GameDay gameDay) {

    /** 인원 지표. previous 는 한 주 전 같은 창(자료가 그만큼 없으면 null), trend 는 3명 이상 차이일 때만 UP/DOWN. */
    public record Count(long value, Long previous, String trend) {
    }

    /** 비율 지표. previous 는 한 주 전 비율(%), trend 는 분자 인원 차이로 정한다. */
    public record Rate(long numerator, long denominator, Double pct, String display, Double previous, String trend) {
    }

    public record Summary(Count dau, Count wau, Count mau, Rate d7) {
    }

    /** step: SIGNUP, LEAGUE, FIRST_FILL, SECOND_FILL, HELD_AT_SETTLEMENT. */
    public record FunnelStep(String step, long count, long denominator, Double pct, String display) {
    }

    /** lowestStep: 앞 단계 대비 도달률이 가장 낮은 단계. 대상이 없으면 null. */
    public record Funnel(long eligible, List<FunnelStep> steps, String lowestStep) {
    }

    public record SignupDropoff(long start, long kakaoCancel, long leftAtConsent, long other, long done) {
    }

    /** 어제(한국 날짜) 수집 상태. lateRatio 는 % (소수 첫째 자리). */
    public record Ingest(LocalDate kstDay, long serverEvents, long clientEvents, long dropped,
                         Map<String, Long> rejected, double lateRatio, Instant summaryFinishedAt, boolean warning) {
    }

    /** 아직 다 지나지 않은 칸은 active·pct·level 이 null 이고 display 가 "—". */
    public record RetentionCell(int week, Long active, long size, Double pct, String display, String level) {
    }

    /** cohort: 주는 "2027-W14", 월로 합친 행은 "2027-04". */
    public record RetentionRow(String cohort, String label, long size, List<RetentionCell> cells) {
    }

    /** hiddenCount: 월로 합쳐도 5명 미만이라 숨긴 인원. */
    public record Retention(List<RetentionRow> rows, long hiddenCount) {
    }

    public record FeatureUsage(String feature, long users, double pct, String diff) {
    }

    public record GameDayPoint(LocalDate date, long dau, boolean hasGame) {
    }

    /** afterGameRatio: 경기 있는 날 DAU 중 경기 종료 뒤 2시간 안에 활성 기록이 있는 사람의 비율(%)의 평균. 경기일이 없으면 null. */
    public record GameDay(List<GameDayPoint> days, Double afterGameRatio) {
    }
}
