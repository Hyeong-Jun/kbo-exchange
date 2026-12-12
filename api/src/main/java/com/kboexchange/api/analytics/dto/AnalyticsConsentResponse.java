package com.kboexchange.api.analytics.dto;

import java.time.Instant;

/**
 * GET·PUT /api/me/analytics-consent 응답(USR-03).
 *
 * @param changedAt       마지막으로 바뀐 시각. 동의 행이 없는 계정(가입 절차 밖에서 만든 계정)이면 null
 * @param deletionPending OFF 이고, 바뀐 시각이 철회 삭제 작업의 마지막 완료 시각보다 뒤(아직 지우지 않음)
 */
public record AnalyticsConsentResponse(String state, Instant changedAt, boolean deletionPending) {
}
