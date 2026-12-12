package com.kboexchange.domain.user.domain;

/**
 * 사용자 역할(tb_users.role). 운영자는 DB에서 직접 ADMIN 으로 바꾼다(README '로컬 실행').
 * 역할은 세션에 넣지 않고 요청마다 DB에서 읽으므로, 권한을 빼면 다음 요청부터 막힌다.
 */
public enum UserRole {
    USER,
    ADMIN
}
