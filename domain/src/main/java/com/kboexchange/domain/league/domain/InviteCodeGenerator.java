package com.kboexchange.domain.league.domain;

import java.security.SecureRandom;

/**
 * 초대 코드 생성. 대문자·숫자 8자이고, 서로 헷갈리는 0 O 1 I 는 쓰지 않는다(docs/api/league.md).
 * 암호학적 난수를 쓴다. 32글자 중 8자리라 40비트, 추측해서 들어오기는 어렵다.
 */
public final class InviteCodeGenerator {

    /** 0 O 1 I 를 뺀 32글자. */
    public static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final SecureRandom random = new SecureRandom();

    public String next() {
        StringBuilder sb = new StringBuilder(LeagueInvite.CODE_LENGTH);
        for (int i = 0; i < LeagueInvite.CODE_LENGTH; i++) {
            sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** 사용자가 입력한 코드가 코드 모양인지. 소문자는 대문자로 고쳐서 본다. */
    public static boolean looksLikeCode(String value) {
        if (value == null || value.length() != LeagueInvite.CODE_LENGTH) {
            return false;
        }
        for (char c : value.toUpperCase().toCharArray()) {
            if (ALPHABET.indexOf(c) < 0) {
                return false;
            }
        }
        return true;
    }
}
