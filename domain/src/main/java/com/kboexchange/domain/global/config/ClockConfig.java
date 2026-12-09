package com.kboexchange.domain.global.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** 서비스는 Instant.now() 대신 이 Clock을 받는다. 테스트에서 시각을 고정하기 위해서다. */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
