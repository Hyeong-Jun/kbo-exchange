package com.kboexchange.api.global.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 앱 공통 설정.
 *
 * @param baseUrl 프런트 출처(APP_BASE_URL). 초대 링크 `{baseUrl}/invite/{code}` 와 카카오 Redirect URI 의 바탕이다
 */
@ConfigurationProperties(prefix = "app")
public record AppProperties(String baseUrl) {

    /** 끝의 슬래시를 떼고 경로를 붙인다. */
    public String url(String path) {
        String base = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        return base + path;
    }
}
