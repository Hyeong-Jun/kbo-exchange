package com.kboexchange.domain.user.domain;

import java.util.List;

/** 필수 동의 3개 중 하나라도 빠진 가입 요청. 서버는 이 요청을 거부한다(USR-01 완료 기준). */
public class RequiredAgreementMissingException extends RuntimeException {

    private final List<AgreementType> missing;

    public RequiredAgreementMissingException(List<AgreementType> missing) {
        super("필수 약관 동의가 빠졌습니다: " + missing);
        this.missing = List.copyOf(missing);
    }

    public List<AgreementType> getMissing() {
        return missing;
    }
}
