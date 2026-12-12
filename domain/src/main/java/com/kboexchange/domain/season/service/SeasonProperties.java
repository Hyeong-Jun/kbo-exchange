package com.kboexchange.domain.season.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 시즌 설정.
 *
 * @param openingPrice 개막 기준가(P). docs/screens.md 핵심 규칙 '개막 기준가는 모두 10,000P'. 가격 규칙 테이블로 옮길지는
 *                     docs/decisions-pending.md 에 남겼다
 */
@ConfigurationProperties(prefix = "app.season")
public record SeasonProperties(@DefaultValue("10000") long openingPrice) {

    public SeasonProperties {
        if (openingPrice <= 0) {
            throw new IllegalArgumentException("개막 기준가는 0보다 커야 합니다: " + openingPrice);
        }
    }
}
