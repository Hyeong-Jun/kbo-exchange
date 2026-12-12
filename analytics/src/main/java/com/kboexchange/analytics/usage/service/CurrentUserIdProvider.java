package com.kboexchange.analytics.usage.service;

import java.util.Optional;

/**
 * 지금 요청의 로그인 사용자 ID. analytics 는 웹·보안 설정을 모르므로 api 모듈이 세션에서 읽어 구현한다.
 * 구현이 없으면(batch 서버) 서버 사용 기록을 남기지 않는다.
 */
public interface CurrentUserIdProvider {

    Optional<Long> currentUserId();
}
