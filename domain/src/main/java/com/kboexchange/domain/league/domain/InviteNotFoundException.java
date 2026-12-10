package com.kboexchange.domain.league.domain;

/** 없는 초대 코드. 모양이 아예 코드 같지 않은 값도 여기로 본다(코드를 더 알려 주지 않기 위해). */
public class InviteNotFoundException extends RuntimeException {

    public InviteNotFoundException(String code) {
        super("초대 코드를 찾을 수 없습니다: " + code);
    }
}
