package com.kboexchange.domain.league.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 리그 설정. 정원 상한(20명)은 코드 상수가 아니라 설정에서 읽고, 리그를 만들 때 그 행에 복사한다(tb_leagues.max_members).
 * 그래서 설정을 바꿔도 이미 있는 리그의 정원은 그대로다.
 *
 * @param maxMembers 새 리그의 정원. 기본 20(docs/screens.md 핵심 규칙 '2~20명')
 */
@ConfigurationProperties(prefix = "app.league")
public record LeagueProperties(@DefaultValue("20") int maxMembers) {
}
