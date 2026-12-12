package com.kboexchange.domain.ops.domain;

/** 알림을 보낸 곳. */
public enum AlertChannel {
    /** 디스코드·슬랙 웹훅. */
    WEBHOOK,
    /** 웹훅 주소가 없어 서버 로그(WARN)로만 남김. */
    LOG
}
