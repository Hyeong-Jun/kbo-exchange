package com.kboexchange.domain.user.domain;

import java.util.regex.Pattern;

/**
 * 닉네임(USR-01 ⑤, MY-01 ⑤). 규칙은 docs/api/auth.md '닉네임 규칙'.
 *
 * <ul>
 *   <li>앞뒤 공백을 자른 뒤 한글(완성형 가-힣)·영문·숫자만, 2~10자. 가운데 공백, 특수문자, 자음·모음만 있는 글자, 이모지는 받지 않는다</li>
 *   <li>다른 사람과 같아도 된다(유일 제약 없음)</li>
 *   <li>리그 순위·멤버 목록에 보이는 이름이라 분석 기록에는 넣지 않는다</li>
 * </ul>
 *
 * @param value 앞뒤 공백을 잘라 낸, 규칙에 맞는 값
 */
public record Nickname(String value) {

    /** 프런트와 같은 규칙. 허용 문자가 모두 BMP 한 글자라 String 길이가 곧 글자 수다. */
    private static final Pattern RULE = Pattern.compile("[가-힣A-Za-z0-9]{2,10}");

    /**
     * @throws InvalidNicknameException 값이 없거나 규칙에 맞지 않을 때
     */
    public Nickname {
        if (value == null || !RULE.matcher(value).matches()) {
            throw new InvalidNicknameException();
        }
    }

    /**
     * 사용자가 적은 값에서 앞뒤 공백을 잘라 닉네임을 만든다. 리그 이름과 같게 {@link String#strip()}으로 자른다.
     *
     * @throws InvalidNicknameException 값이 없거나, 자른 뒤 규칙에 맞지 않을 때
     */
    public static Nickname of(String raw) {
        return new Nickname(raw == null ? null : raw.strip());
    }
}
