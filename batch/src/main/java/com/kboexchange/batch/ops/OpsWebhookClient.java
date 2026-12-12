package com.kboexchange.batch.ops;

import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

/**
 * 운영자 웹훅 발송. 본문은 슬랙 형식 {"text": "..."}이고 디스코드도 주소 끝 /slack 으로 같은 본문을 받는다.
 *
 * <p>헥사고날 포트로 두지 않았다. 포트는 출처가 바뀔 수 있는 외부 연동 두 곳(경기 결과 수집, 웹 푸시)에만 쓰고,
 * 이것은 운영자용 알림 하나라 평범한 컴포넌트로 둔다(README '구조 결정').
 *
 * <p>웹훅 주소는 비밀값이다. 예외 메시지에 주소가 들어갈 수 있어 호출하는 쪽은 예외 종류와 상태 코드만 남긴다.
 */
@Component
public class OpsWebhookClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(10);

    private final OpsAlertProperties properties;
    private final RestClient restClient;

    public OpsWebhookClient(OpsAlertProperties properties) {
        this.properties = properties;
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        requestFactory.setReadTimeout(READ_TIMEOUT);
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    /** 웹훅 주소가 설정됐는지. */
    public boolean configured() {
        return properties.hasWebhook();
    }

    /**
     * 문구를 보낸다. 2xx 가 아니면 예외.
     *
     * @throws IllegalStateException 주소가 없음
     */
    public void send(String text) {
        if (!configured()) {
            throw new IllegalStateException("웹훅 주소가 없습니다(OPS_ALERT_WEBHOOK_URL)");
        }
        restClient.post()
                .uri(URI.create(properties.webhookUrl()))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("text", text))
                .retrieve()
                .toBodilessEntity();
    }
}
