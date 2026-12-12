package com.kboexchange.batch;

import com.kboexchange.batch.collector.GameScheduleSyncJob;
import com.kboexchange.batch.collector.adapter.NoGameResultSource;
import com.kboexchange.batch.collector.port.GameResultSource;
import com.kboexchange.batch.ops.OpsAlertJob;
import com.kboexchange.batch.season.SeasonResetJob;
import com.kboexchange.batch.settlement.SettlementJob;
import com.kboexchange.batch.user.LoginLogPurgeJob;
import com.kboexchange.batch.user.WithdrawnUserPurgeJob;
import com.kboexchange.domain.market.service.PriceRuleService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * batch 서버가 테스트 DB에 붙어 뜨고, domain 모듈의 빈과 스케줄 작업을 찾는지 본다.
 * test 프로필은 메인 설정 위에 DB 주소를 덮어쓰고 스케줄링을 끈다(application-test.yml).
 */
@SpringBootTest
@ActiveProfiles("test")
class BatchApplicationTest {

    @Autowired
    private PriceRuleService priceRuleService;
    @Autowired
    private LoginLogPurgeJob loginLogPurgeJob;
    @Autowired
    private WithdrawnUserPurgeJob withdrawnUserPurgeJob;
    @Autowired
    private SettlementJob settlementJob;
    @Autowired
    private GameScheduleSyncJob scheduleSyncJob;
    @Autowired
    private OpsAlertJob opsAlertJob;
    @Autowired
    private SeasonResetJob seasonResetJob;
    @Autowired
    private GameResultSource gameResultSource;
    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("컨텍스트가 뜨고 domain 모듈의 서비스와 스케줄 작업이 주입된다")
    void contextLoadsWithDomainBeans() {
        assertThat(priceRuleService).isNotNull();
        assertThat(loginLogPurgeJob).isNotNull();
        assertThat(withdrawnUserPurgeJob).isNotNull();
        assertThat(settlementJob).isNotNull();
        assertThat(scheduleSyncJob).isNotNull();
        assertThat(opsAlertJob).isNotNull();
        assertThat(seasonResetJob).isNotNull();
    }

    @Test
    @DisplayName("출처 설정이 없으면 '출처 없음' 어댑터가 쓰이고, 테스트 프로필에서는 스케줄링이 꺼져 있다")
    void defaultsInTest() {
        assertThat(gameResultSource).isInstanceOf(NoGameResultSource.class);
        assertThat(gameResultSource.fetch(java.time.LocalDate.now(), java.time.LocalDate.now())).isEmpty();
        assertThat(context.getBeanNamesForType(ScheduledAnnotationBeanPostProcessor.class)).isEmpty();
    }
}
