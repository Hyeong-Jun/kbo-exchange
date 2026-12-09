package com.kboexchange.domain.user.dto;

import com.kboexchange.domain.user.domain.ConsentState;

import java.time.Instant;

/** 로그인한 사용자 자신의 정보(GET /api/me). 다른 사람의 것을 보여 주는 데 쓰지 않는다. */
public record MeView(Long userId,
                     String nickname,
                     ConsentState analyticsConsent,
                     boolean isInternal,
                     Instant createdAt) {
}
