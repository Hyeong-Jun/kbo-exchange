package com.kboexchange.api.auth.service;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 약관 설정. 현재 약관 버전은 GET /api/auth/signup-state 로 내려 주고,
 * POST /api/signup 의 termsVersion 이 이 값과 다르면 409 로 거부한다.
 *
 * @param version 현재 약관 버전(예: 2026-12-01)
 */
@ConfigurationProperties(prefix = "app.terms")
public record TermsProperties(String version) {
}
