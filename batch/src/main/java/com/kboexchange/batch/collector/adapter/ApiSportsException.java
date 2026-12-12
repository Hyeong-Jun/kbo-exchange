package com.kboexchange.batch.collector.adapter;

/**
 * API-Sports 호출 실패(HTTP 오류, 연결 실패, 응답 errors, 읽을 수 없는 응답). 메시지에는 API 키를 넣지 않는다.
 * 원인 예외도 붙이지 않는다(원인 메시지에 무엇이 섞일지 알 수 없어서). 수집기는 예외 종류만 로그에 남긴다.
 */
public class ApiSportsException extends RuntimeException {

    public ApiSportsException(String message) {
        super(message);
    }
}
