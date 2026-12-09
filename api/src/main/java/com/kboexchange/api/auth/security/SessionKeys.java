package com.kboexchange.api.auth.security;

/** 세션 속성 이름. 가입 대기 상태와 로그인 뒤 돌아갈 경로를 세션에 둔다(docs/api/auth.md '흐름'). */
public final class SessionKeys {

    /** 카카오 인증은 끝났지만 아직 회원이 아닌 사람의 카카오 회원번호. 가입이 끝나면 지운다. */
    public static final String PENDING_KAKAO_ID = "PENDING_KAKAO_ID";

    /** 로그인·가입 뒤 돌아갈 같은 출처 경로(예: 초대 링크). */
    public static final String AUTH_NEXT = "AUTH_NEXT";

    private SessionKeys() {
    }
}
