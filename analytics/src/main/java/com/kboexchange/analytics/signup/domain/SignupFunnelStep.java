package com.kboexchange.analytics.signup.domain;

/**
 * 가입 퍼널 단계(tb_signup_funnel_daily.step). 개수만 세고 사람·기기를 가리키는 값은 남기지 않는다.
 * '동의 화면에서 나감' = KAKAO_AUTH_OK − SIGNUP_DONE 으로 서버가 계산한다(USR-01 ①, ADM-01 ⑤).
 */
public enum SignupFunnelStep {
    /** 카카오 버튼을 눌렀다(이 기기에서 로그인을 끝낸 적이 없을 때만 브라우저가 보낸다) */
    SIGNUP_START,
    /** 카카오 인증이 취소·실패해 로그인 화면으로 돌아왔다. reason = kakao_cancel, other */
    SIGNUP_FAIL,
    /** 카카오 인증 성공(아직 회원이 아닌 사람). 서버가 센다 */
    KAKAO_AUTH_OK,
    /** 가입 완료. 서버가 센다 */
    SIGNUP_DONE
}
