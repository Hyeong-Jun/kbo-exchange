package com.kboexchange.domain.global;

import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * 테스트 DB(kbo_exchange_test)를 비우고 마이그레이션을 처음부터 다시 적용한다.
 * 테스트는 H2나 Testcontainers 없이 실제 MariaDB에서 실제 DDL로 돈다(CLAUDE.md '스택').
 * clean은 테스트 설정(spring.flyway.clean-disabled=false)에서만 허용된다.
 */
@TestConfiguration
public class FlywayCleanMigrateConfig {

    @Bean
    FlywayMigrationStrategy cleanThenMigrate() {
        return flyway -> {
            flyway.clean();
            flyway.migrate();
        };
    }
}
