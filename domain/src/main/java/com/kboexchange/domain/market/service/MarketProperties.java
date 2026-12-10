package com.kboexchange.domain.market.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * 시세·마감 설정. 운영 기준치는 코드 상수가 아니라 설정에서 읽는다.
 *
 * @param settlementDelayAllowance 경기 종료 뒤 이 시간이 지나도 정산이 안 끝나면 '정산 지연'(docs/screens.md MKT-02 정산 규칙: 30분)
 * @param recentGameDays           구단 상세 '최근 경기' 줄 수(경기 없는 날 포함, 기본 10일)
 */
@ConfigurationProperties(prefix = "app.market")
public record MarketProperties(@DefaultValue("30m") Duration settlementDelayAllowance,
                               @DefaultValue("10") int recentGameDays) {
}
