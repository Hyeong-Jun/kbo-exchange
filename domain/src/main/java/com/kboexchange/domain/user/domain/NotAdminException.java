package com.kboexchange.domain.user.domain;

/** 운영자(ADMIN)만 할 수 있는 작업. */
public class NotAdminException extends RuntimeException {

    public NotAdminException(Long userId) {
        super("운영자가 아닙니다: userId=" + userId);
    }
}
