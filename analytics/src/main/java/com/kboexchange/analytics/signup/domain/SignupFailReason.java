package com.kboexchange.analytics.signup.domain;

/** SIGNUP_FAIL 의 이유(tb_signup_funnel_daily.reason). */
public enum SignupFailReason {
    /** 사용자가 카카오 동의 화면에서 취소(OAuth 오류 access_denied → /login?error=kakao_cancel) */
    KAKAO_CANCEL("kakao_cancel"),
    /** 그 밖의 실패 */
    OTHER("other");

    private final String code;

    SignupFailReason(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /** 모르는 값이나 없으면 other. */
    public static SignupFailReason fromCode(String code) {
        return KAKAO_CANCEL.code.equals(code) ? KAKAO_CANCEL : OTHER;
    }
}
