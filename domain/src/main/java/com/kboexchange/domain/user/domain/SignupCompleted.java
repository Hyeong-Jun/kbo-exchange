package com.kboexchange.domain.user.domain;

import java.time.Instant;

/**
 * 가입이 끝났다는 스프링 이벤트. domain 은 analytics 모듈을 모르므로(docs/api/analytics.md '모듈과 의존')
 * 가입 퍼널 개수(SIGNUP_DONE)는 analytics 쪽 리스너가 커밋 뒤에 이 이벤트를 받아 올린다.
 *
 * @param userId 새 사용자 ID
 * @param at     가입 시각(UTC)
 */
public record SignupCompleted(Long userId, Instant at) {
}
