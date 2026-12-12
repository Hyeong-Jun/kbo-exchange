package com.kboexchange.analytics.event.domain;

/** 이벤트 하나를 거부한 이유(docs/api/analytics.md '수집 API'). 응답과 tb_analytics_ingest_daily.rejected 의 키. */
public enum RejectReason {
    /** 사전에 없는 이벤트 이름(서버 이벤트 이름을 브라우저가 보낸 것 포함) */
    UNKNOWN_EVENT,
    /** 사전에 없는 속성, 빠진 필수 속성, 허용하지 않는 값 */
    INVALID_PROPS,
    /** 최대 길이를 넘은 값 */
    TOO_LONG,
    /** 형식 오류(eventId·anonId 가 UUID 아님, 시각을 못 읽음, 타입이 다름) */
    INVALID_FORMAT,
    /** 로그인 전 기록인데 그 기기에 처음 연결된 계정이 세션 사용자가 아님 */
    OTHER_USER_DEVICE
}
