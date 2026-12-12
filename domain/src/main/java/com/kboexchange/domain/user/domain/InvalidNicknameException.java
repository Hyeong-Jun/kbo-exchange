package com.kboexchange.domain.user.domain;

/**
 * 닉네임이 규칙(앞뒤 공백을 자른 뒤 한글·영문·숫자 2~10자)에 맞지 않을 때. api 는 400 INVALID_NICKNAME 으로 바꾼다.
 * 사용자가 적은 값은 메시지에 넣지 않는다(로그에 남지 않게).
 */
public class InvalidNicknameException extends RuntimeException {

    public InvalidNicknameException() {
        super("닉네임이 규칙에 맞지 않습니다(한글·영문·숫자 2~10자)");
    }
}
