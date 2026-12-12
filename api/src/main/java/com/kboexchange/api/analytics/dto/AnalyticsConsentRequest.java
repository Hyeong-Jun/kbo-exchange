package com.kboexchange.api.analytics.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** PUT /api/me/analytics-consent 본문. */
public record AnalyticsConsentRequest(@NotNull @Pattern(regexp = "ON|OFF") String state) {
}
