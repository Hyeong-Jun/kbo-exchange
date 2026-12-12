package com.kboexchange.analytics.event.service;

/** 묶음 전체가 틀렸다(50개 넘음, 64KB 넘음, JSON 아님, sentAt 없음). 아무것도 저장하지 않는다. api 가 400 INVALID_BATCH 로 바꾼다. */
public class InvalidEventBatchException extends RuntimeException {

    public InvalidEventBatchException(String message) {
        super(message);
    }
}
