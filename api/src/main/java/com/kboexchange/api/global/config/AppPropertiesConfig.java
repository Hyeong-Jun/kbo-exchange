package com.kboexchange.api.global.config;

import com.kboexchange.api.auth.service.TermsProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** app.* 설정을 record 로 묶어 주입한다. */
@Configuration
@EnableConfigurationProperties({AppProperties.class, TermsProperties.class})
public class AppPropertiesConfig {
}
