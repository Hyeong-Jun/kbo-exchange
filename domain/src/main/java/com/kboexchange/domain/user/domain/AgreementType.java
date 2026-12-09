package com.kboexchange.domain.user.domain;

/** 가입 때 받는 필수 동의 3개(USR-01 ②). 선택 동의(사용 통계)는 {@link AnalyticsConsent}가 따로 든다. */
public enum AgreementType {
    /** 만 14세 이상 */
    AGE,
    /** 서비스 이용약관 */
    TERMS,
    /** 개인정보 수집·이용 */
    PRIVACY
}
