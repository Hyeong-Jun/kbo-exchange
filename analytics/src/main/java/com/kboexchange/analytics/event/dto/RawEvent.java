package com.kboexchange.analytics.event.dto;

import com.kboexchange.analytics.event.domain.EventSource;

import java.time.Instant;

/**
 * tb_event_raw 한 행. 검사를 통과한 이벤트만 이 모양이 된다.
 *
 * @param propsJson 사전에 있는 속성만 담은 JSON 문자열. 속성이 없으면 null
 * @param clientTs  브라우저 시각. 서버 기록은 null
 * @param eventTs   보정한 발생 시각. kst_day 의 기준
 */
public record RawEvent(String eventId, String name, EventSource source, long userId, String anonId, String screen,
                       String propsJson, Instant clientTs, Instant eventTs, Instant receivedAt, boolean late,
                       String appVersion, String platform) {
}
