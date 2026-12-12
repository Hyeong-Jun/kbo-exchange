package com.kboexchange.domain.global.config;

import com.kboexchange.domain.league.service.LeagueProperties;
import com.kboexchange.domain.market.service.MarketProperties;
import com.kboexchange.domain.season.service.SeasonProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** domain 모듈이 읽는 app.* 설정을 record 로 묶어 주입한다. api와 batch 모두 같은 값을 쓴다. */
@Configuration
@EnableConfigurationProperties({LeagueProperties.class, MarketProperties.class, SeasonProperties.class})
public class DomainPropertiesConfig {
}
