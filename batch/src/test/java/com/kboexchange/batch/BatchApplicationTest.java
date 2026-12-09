package com.kboexchange.batch;

import com.kboexchange.domain.market.service.PriceRuleService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * batch 서버가 테스트 DB에 붙어 뜨고, domain 모듈의 빈을 찾는지 본다.
 * test 프로필은 메인 설정 위에 DB 주소만 덮어쓴다(application-test.yml).
 */
@SpringBootTest
@ActiveProfiles("test")
class BatchApplicationTest {

    @Autowired
    private PriceRuleService priceRuleService;

    @Test
    @DisplayName("컨텍스트가 뜨고 domain 모듈의 서비스가 주입된다")
    void contextLoadsWithDomainBeans() {
        assertThat(priceRuleService).isNotNull();
    }
}
