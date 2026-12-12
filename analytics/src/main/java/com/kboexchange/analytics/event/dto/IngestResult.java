package com.kboexchange.analytics.event.dto;

import java.util.List;

/**
 * POST /api/events 결과(docs/api/analytics.md '수집 API').
 *
 * @param accepted 받은 수. 같은 eventId 재전송도 센다(저장은 한 번)
 * @param rejected 거부한 이벤트와 이유
 * @param consent  사용 통계 동의 상태(ON/OFF). OFF 면 트래커가 멈추고 큐를 비운다
 */
public record IngestResult(int accepted, List<Rejected> rejected, String consent) {

    public static final String CONSENT_ON = "ON";
    public static final String CONSENT_OFF = "OFF";

    public record Rejected(String eventId, String reason) {
    }

    public static IngestResult consentOff() {
        return new IngestResult(0, List.of(), CONSENT_OFF);
    }
}
