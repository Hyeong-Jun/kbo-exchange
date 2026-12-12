package com.kboexchange.analytics.event.domain;

/** 이벤트 출처(tb_event_raw.source, tb_analytics_ingest_daily.source). */
public enum EventSource {
    /** 조회 API 의 @TrackUsage */
    SERVER("server"),
    /** 브라우저 트래커(POST /api/events) */
    CLIENT("client");

    private final String code;

    EventSource(String code) {
        this.code = code;
    }

    /** DB 에 저장하는 값. */
    public String code() {
        return code;
    }

    public static EventSource fromCode(String code) {
        for (EventSource s : values()) {
            if (s.code.equals(code)) {
                return s;
            }
        }
        throw new IllegalArgumentException("모르는 출처: " + code);
    }
}
