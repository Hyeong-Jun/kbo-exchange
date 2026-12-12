package com.kboexchange.batch.collector.adapter;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.net.URI;
import java.time.ZoneId;

/**
 * API-Sports(야구) 출처 설정. app.collector.source=api-sports 일 때만 쓴다.
 *
 * @param key      API 키(환경 변수 API_SPORTS_KEY). 비밀값이라 저장소·로그·예외 메시지에 남기지 않는다.
 *                 {@link #toString()}도 가린다
 * @param baseUrl  API 주소. 기본 https://v1.baseball.api-sports.io
 * @param leagueId KBO 리그 ID. 기본 5
 * @param timezone 응답 시각과 date 조회 기준 시간대. 기본 Asia/Seoul(KST 경기일로 묻기 위해)
 */
@ConfigurationProperties(prefix = "app.collector.api-sports")
public record ApiSportsProperties(String key,
                                  @DefaultValue("https://v1.baseball.api-sports.io") URI baseUrl,
                                  @DefaultValue("5") int leagueId,
                                  @DefaultValue("Asia/Seoul") ZoneId timezone) {

    public boolean hasKey() {
        return key != null && !key.isBlank();
    }

    /** 키는 비밀값이라 있는지만 보인다. */
    @Override
    public String toString() {
        return "ApiSportsProperties[key=" + (hasKey() ? "****" : "") + ", baseUrl=" + baseUrl + ", leagueId="
                + leagueId + ", timezone=" + timezone + "]";
    }
}
