package com.kboexchange.batch.global.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 스케줄링 켜기. 작업은 도메인별 패키지의 *Job 이다(수집·정산 5분, 알림 1분, 시즌 초기화 매시, 탈퇴 삭제 03:30 등).
 * 테스트는 app.scheduling.enabled=false 로 끈다. 1분·5분 작업이 테스트 데이터를 건드리지 않게 하고, 테스트가 작업 메서드를
 * 직접 부른다.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "app.scheduling.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {
}
