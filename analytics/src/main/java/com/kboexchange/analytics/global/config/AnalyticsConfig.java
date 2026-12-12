package com.kboexchange.analytics.global.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** analytics 모듈 설정 묶음. api 와 batch 가 같은 값을 읽는다. */
@Configuration
@EnableConfigurationProperties(AnalyticsProperties.class)
public class AnalyticsConfig {
}
