package com.kboexchange.analytics.job.domain;

/** tb_job_runs.job_name. 행은 V9 가 미리 넣고, 없으면 잠글 때 만든다. */
public final class JobNames {

    /** 매일 04:00 사용 통계 철회자 삭제. 마지막 완료 시각이 deletionPending 의 기준 */
    public static final String ANALYTICS_CONSENT_PURGE = "ANALYTICS_CONSENT_PURGE";
    /** 매일 04:30 일간 요약. 마지막 완료 시각이 관리자 화면의 기준 시각(asOf) */
    public static final String DAILY_ACTIVITY_SUMMARY = "DAILY_ACTIVITY_SUMMARY";
    /** 매일 04:50 보관 기간 삭제 */
    public static final String ANALYTICS_RETENTION = "ANALYTICS_RETENTION";

    private JobNames() {
    }
}
