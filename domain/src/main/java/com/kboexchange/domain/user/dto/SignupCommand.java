package com.kboexchange.domain.user.dto;

import java.util.Objects;

/**
 * 가입 요청 한 건. 카카오 인증을 마친 회원번호, 닉네임, 동의 결과를 담는다(USR-01 ④·⑤).
 *
 * @param kakaoId        카카오 회원번호
 * @param nickname       사용자가 적은 닉네임 그대로. 앞뒤 공백 자르기와 규칙 검사는 가입 서비스가 한다
 * @param age            만 14세 이상(필수)
 * @param terms          서비스 이용약관(필수)
 * @param privacy        개인정보 수집·이용(필수)
 * @param analytics      사용 통계(선택, 기본 꺼짐)
 * @param termsVersion   동의한 약관 버전
 */
public record SignupCommand(String kakaoId,
                            String nickname,
                            boolean age,
                            boolean terms,
                            boolean privacy,
                            boolean analytics,
                            String termsVersion) {

    public SignupCommand {
        Objects.requireNonNull(kakaoId, "kakaoId");
        Objects.requireNonNull(termsVersion, "termsVersion");
    }
}
