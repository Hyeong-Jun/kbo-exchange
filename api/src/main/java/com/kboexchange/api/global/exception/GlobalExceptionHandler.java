package com.kboexchange.api.global.exception;

import com.kboexchange.domain.user.domain.RequiredAgreementMissingException;
import com.kboexchange.domain.user.domain.UserNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 예외를 { code, message } 응답으로 바꾼다. 메시지는 사용자에게 보여 줄 한국어 문장이다. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApi(ApiException e) {
        return ResponseEntity.status(e.getStatus()).body(new ErrorResponse(e.getCode(), e.getMessage()));
    }

    @ExceptionHandler(RequiredAgreementMissingException.class)
    public ResponseEntity<ErrorResponse> handleRequiredAgreementMissing(RequiredAgreementMissingException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("REQUIRED_AGREEMENT_MISSING", "필수 약관에 모두 동의해야 가입할 수 있어요."));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<ErrorResponse> handleInvalidRequest(Exception e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("INVALID_REQUEST", "요청 내용이 올바르지 않아요."));
    }

    /** 세션은 살아 있는데 계정이 없는 경우(삭제 배치 뒤). 다시 로그인하게 한다. */
    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleUserNotFound(UserNotFoundException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("UNAUTHORIZED", "로그인이 필요해요."));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception e) {
        log.error("처리하지 못한 오류", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("INTERNAL_ERROR", "잠시 문제가 생겼어요. 다시 시도해 주세요."));
    }
}
