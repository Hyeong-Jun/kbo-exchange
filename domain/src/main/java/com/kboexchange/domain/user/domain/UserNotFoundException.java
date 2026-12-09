package com.kboexchange.domain.user.domain;

/** 사용자 ID로 찾았는데 없을 때. 세션은 살아 있는데 계정이 지워진 경우에 난다. */
public class UserNotFoundException extends RuntimeException {

    public UserNotFoundException(Long userId) {
        super("사용자를 찾을 수 없습니다: id=" + userId);
    }
}
