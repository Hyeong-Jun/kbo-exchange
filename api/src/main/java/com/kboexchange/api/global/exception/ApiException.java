package com.kboexchange.api.global.exception;

import org.springframework.http.HttpStatus;

/** 상태 코드와 오류 코드를 정해 던지는 예외. {@link GlobalExceptionHandler}가 그대로 응답으로 바꾼다. */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }
}
