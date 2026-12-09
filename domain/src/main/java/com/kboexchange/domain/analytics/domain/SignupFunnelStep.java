package com.kboexchange.domain.analytics.domain;

/**
 * 가입 퍼널 단계(tb_signup_funnel_daily.step). 개수만 세고 사람을 가리키는 값은 남기지 않는다.
 * '동의 화면에서 나감' = KAKAO_AUTH_OK − SIGNUP_DONE 으로 서버가 계산한다(USR-01 ①, ADM-01 ⑤).
 */
public enum SignupFunnelStep {
    /** 카카오 인증 성공(아직 회원이 아닌 사람) */
    KAKAO_AUTH_OK,
    /** 가입 완료 */
    SIGNUP_DONE
}
