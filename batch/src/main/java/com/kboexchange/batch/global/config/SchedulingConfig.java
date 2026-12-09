package com.kboexchange.batch.global.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 스케줄링 켜기. 실제 작업(5분마다 정산 등)은 5단계에서 com.kboexchange.batch.settlement 아래에 둔다. */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
