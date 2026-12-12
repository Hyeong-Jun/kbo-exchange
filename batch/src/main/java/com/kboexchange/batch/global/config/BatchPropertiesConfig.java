package com.kboexchange.batch.global.config;

import com.kboexchange.batch.collector.adapter.ApiSportsProperties;
import com.kboexchange.batch.ops.OpsAlertProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** batch 모듈 설정 묶음(app.ops-alert.*, app.collector.api-sports.*). */
@Configuration
@EnableConfigurationProperties({OpsAlertProperties.class, ApiSportsProperties.class})
public class BatchPropertiesConfig {
}
