package com.kboexchange.batch.ops;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 운영자 알림 설정.
 *
 * @param webhookUrl      슬랙 형식 웹훅 주소(환경 변수 OPS_ALERT_WEBHOOK_URL). 디스코드는 주소 끝에 /slack 을 붙인다.
 *                        비밀값이라 저장소·로그에 남기지 않는다. 비어 있으면 알림을 로그로만 남긴다
 * @param unfinishedAfter 경기 시작 뒤 이만큼 지나도 종료·취소되지 않으면 경기 미종료 알림(GAME_UNFINISHED)을 보낸다.
 *                        기본 6시간
 */
@ConfigurationProperties(prefix = "app.ops-alert")
public record OpsAlertProperties(String webhookUrl, @DefaultValue("6h") Duration unfinishedAfter) {

    private static final Duration DEFAULT_UNFINISHED_AFTER = Duration.ofHours(6);

    public OpsAlertProperties {
        if (unfinishedAfter == null) {
            unfinishedAfter = DEFAULT_UNFINISHED_AFTER;
        }
        if (unfinishedAfter.isNegative() || unfinishedAfter.isZero()) {
            throw new IllegalArgumentException("app.ops-alert.unfinished-after 는 0보다 커야 한다");
        }
    }

    public boolean hasWebhook() {
        return webhookUrl != null && !webhookUrl.isBlank();
    }

    /** 웹훅 주소는 비밀값이라 보이지 않게 한다. */
    @Override
    public String toString() {
        return "OpsAlertProperties[webhookUrl=" + (hasWebhook() ? "****" : "") + ", unfinishedAfter=" + unfinishedAfter
                + "]";
    }
}
