package com.kboexchange.batch.ops;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 운영자 알림 설정.
 *
 * @param webhookUrl 슬랙 형식 웹훅 주소(환경 변수 OPS_ALERT_WEBHOOK_URL). 디스코드는 주소 끝에 /slack 을 붙인다.
 *                   비밀값이라 저장소·로그에 남기지 않는다. 비어 있으면 알림을 로그로만 남긴다
 */
@ConfigurationProperties(prefix = "app.ops-alert")
public record OpsAlertProperties(String webhookUrl) {

    public boolean hasWebhook() {
        return webhookUrl != null && !webhookUrl.isBlank();
    }
}
