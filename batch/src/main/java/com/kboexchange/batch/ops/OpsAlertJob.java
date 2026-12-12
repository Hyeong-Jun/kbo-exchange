package com.kboexchange.batch.ops;

import com.kboexchange.domain.ops.domain.AlertChannel;
import com.kboexchange.domain.ops.domain.OpsAlert;
import com.kboexchange.domain.ops.service.OpsAlertService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientResponseException;

import java.time.Clock;

/**
 * 운영자 알림 발송. 1분마다 정산 지연(종료 30분 뒤 미정산)과 경기 미종료(시작 6시간 뒤에도 종료·취소 안 됨)를 찾아
 * 알림 행을 만들고, 아직 못 보낸 알림을 웹훅으로 보낸다(docs/api/settlement.md '정산 지연 알림').
 * 개막일 없음 알림은 수집기가 만들고 여기서 함께 보낸다.
 *
 * <ul>
 *   <li>웹훅 주소가 없으면 WARN 로그로 남기고 channel=LOG 로 보낸 것으로 친다.</li>
 *   <li>보내기에 실패하면 attempts·last_error 를 남기고 다음 확인에서 다시 보낸다(최대 3번).</li>
 *   <li>last_error 와 로그에는 예외 종류와 상태 코드만 남긴다. 예외 메시지에 비밀값인 웹훅 주소가 들어갈 수 있다.</li>
 * </ul>
 */
@Component
public class OpsAlertJob {

    private static final Logger log = LoggerFactory.getLogger(OpsAlertJob.class);

    private final OpsAlertService alertService;
    private final OpsWebhookClient webhookClient;
    private final OpsAlertProperties properties;
    private final Clock clock;

    public OpsAlertJob(OpsAlertService alertService, OpsWebhookClient webhookClient, OpsAlertProperties properties,
                       Clock clock) {
        this.alertService = alertService;
        this.webhookClient = webhookClient;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(cron = "0 * * * * *", zone = "Asia/Seoul")
    public void run() {
        alertService.raiseDelayAlerts(clock.instant());
        alertService.raiseUnfinishedAlerts(clock.instant(), properties.unfinishedAfter());
        for (OpsAlert alert : alertService.pendingAlerts()) {
            deliver(alert);
        }
    }

    private void deliver(OpsAlert alert) {
        if (!webhookClient.configured()) {
            log.warn("운영자 알림(웹훅 주소 없음, 로그로만 남김): {}", alert.getMessage());
            alertService.markSent(alert.getId(), AlertChannel.LOG, clock.instant());
            return;
        }
        try {
            webhookClient.send(alert.getMessage());
            alertService.markSent(alert.getId(), AlertChannel.WEBHOOK, clock.instant());
            log.info("운영자 알림 보냄: alertId={}, {}", alert.getId(), alert.getDedupKey());
        } catch (RuntimeException e) {
            String reason = describe(e);
            alertService.markFailed(alert.getId(), reason);
            log.warn("운영자 알림 보내기 실패(다음 확인에서 다시): alertId={}, 시도 {}번째, {}",
                    alert.getId(), alert.getAttempts() + 1, reason);
        }
    }

    /** 웹훅 주소가 섞이지 않은 실패 이유. */
    static String describe(RuntimeException e) {
        if (e instanceof RestClientResponseException response) {
            return "HTTP " + response.getStatusCode().value();
        }
        return e.getClass().getSimpleName();
    }
}
