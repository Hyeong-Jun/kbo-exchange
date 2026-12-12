package com.kboexchange.api.analytics.dto;

/** POST /api/events/signup 본문. step: start | fail, reason: kakao_cancel | other(fail 일 때). */
public record SignupDropoffRequest(String step, String reason) {
}
