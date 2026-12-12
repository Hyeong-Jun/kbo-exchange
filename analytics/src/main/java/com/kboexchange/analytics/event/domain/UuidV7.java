package com.kboexchange.analytics.event.domain;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

/**
 * UUID v7(RFC 9562): 앞 48비트가 밀리초 시각이라 기본키 삽입 순서가 대체로 시간 순이 된다.
 * 서버 사용 기록의 event_id 에 쓴다. 브라우저도 같은 형식으로 만든다.
 */
public final class UuidV7 {

    private static final SecureRandom RANDOM = new SecureRandom();

    private UuidV7() {
    }

    public static String next(Instant now) {
        long millis = now.toEpochMilli();
        byte[] rand = new byte[10];
        RANDOM.nextBytes(rand);
        long msb = (millis & 0xFFFF_FFFF_FFFFL) << 16;
        msb |= 0x7000L; // 버전 7
        msb |= ((rand[0] & 0x0FL) << 8) | (rand[1] & 0xFFL);
        long lsb = 0x8000_0000_0000_0000L; // 변형(variant) 10
        lsb |= (rand[2] & 0x3FL) << 56;
        for (int i = 3; i < 10; i++) {
            lsb |= (rand[i] & 0xFFL) << (8 * (9 - i));
        }
        return new UUID(msb, lsb).toString();
    }
}
