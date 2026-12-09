package com.kboexchange.domain.user.domain;

/** 사용 통계 동의 상태. 기본값은 OFF다(USR-01 ③). */
public enum ConsentState {
    ON,
    OFF;

    public static ConsentState of(boolean agreed) {
        return agreed ? ON : OFF;
    }
}
