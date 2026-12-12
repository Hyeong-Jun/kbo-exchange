package com.kboexchange.domain.market.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.market.domain.PriceRule;
import com.kboexchange.domain.market.domain.PriceRuleNotFoundException;
import com.kboexchange.domain.market.repository.PriceRuleRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** V1 마이그레이션이 실제 MariaDB에 적용된 뒤 가격 규칙 조회가 맞는지 본다. */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
@Transactional
class PriceRuleServiceTest {

    private static final LocalDate DRAFT_EFFECTIVE_FROM = LocalDate.of(2026, 1, 1);

    @Autowired
    private PriceRuleService priceRuleService;

    @Autowired
    private PriceRuleRepository priceRuleRepository;

    @Test
    @DisplayName("V1 초안 행과 V8 배당 조정 행이 들어 있다")
    void seedRowExists() {
        assertThat(priceRuleRepository.count()).isEqualTo(2);
    }

    @Test
    @DisplayName("2026-12-01 부터는 배당 0.2% 행(V8)을 쓴다. 다른 수치는 초안과 같다")
    void dividendLoweredFromDecember2026() {
        PriceRule rule = priceRuleService.ruleFor(LocalDate.of(2027, 3, 28));

        assertThat(rule.getEffectiveFrom()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(rule.getDividendPct()).isEqualByComparingTo("0.20");
        assertThat(rule.getWinChangePct()).isEqualByComparingTo("2.00");
        assertThat(rule.getMaxChangePct()).isEqualByComparingTo("4.00");
        assertThat(rule.getInitialCash()).isEqualTo(1_000_000L);
        assertThat(priceRuleService.ruleFor(LocalDate.of(2026, 11, 30)).getDividendPct()).isEqualByComparingTo("0.50");
    }

    @Test
    @DisplayName("초안 적용 시작일 이후 경기일은 초안 수치를 돌려준다")
    void ruleForReturnsDraftValues() {
        PriceRule rule = priceRuleService.ruleFor(LocalDate.of(2026, 3, 28));

        assertThat(rule.getEffectiveFrom()).isEqualTo(DRAFT_EFFECTIVE_FROM);
        assertThat(rule.getWinChangePct()).isEqualByComparingTo("2.00");
        assertThat(rule.getMarginThresholdRuns()).isEqualTo(2);
        assertThat(rule.getMarginStepPct()).isEqualByComparingTo("0.30");
        assertThat(rule.getMaxChangePct()).isEqualByComparingTo("4.00");
        assertThat(rule.getDividendPct()).isEqualByComparingTo("0.50");
        assertThat(rule.getInitialCash()).isEqualTo(1_000_000L);
        assertThat(rule.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("적용 시작일 당일부터 새 규칙을 쓰고, 그 전날까지는 이전 규칙을 쓴다")
    void ruleForPicksLatestEffectiveRowOnOrBeforeGameDate() {
        LocalDate newEffectiveFrom = LocalDate.of(2026, 4, 1);
        priceRuleRepository.save(new PriceRule(
                newEffectiveFrom,
                new BigDecimal("2.50"), 2, new BigDecimal("0.30"), new BigDecimal("4.00"),
                new BigDecimal("0.40"), 1_000_000L, "테스트: 시범경기 뒤 조정", Instant.now()));

        assertThat(priceRuleService.ruleFor(newEffectiveFrom.minusDays(1)).getEffectiveFrom())
                .isEqualTo(DRAFT_EFFECTIVE_FROM);
        assertThat(priceRuleService.ruleFor(newEffectiveFrom).getEffectiveFrom())
                .isEqualTo(newEffectiveFrom);
        assertThat(priceRuleService.ruleFor(newEffectiveFrom.plusMonths(6)).getWinChangePct())
                .isEqualByComparingTo("2.50");
    }

    @Test
    @DisplayName("첫 적용 시작일보다 앞선 경기일에는 유효한 규칙이 없다")
    void ruleForThrowsWhenNoRuleIsEffectiveYet() {
        LocalDate beforeAnyRule = DRAFT_EFFECTIVE_FROM.minusDays(1);

        assertThatThrownBy(() -> priceRuleService.ruleFor(beforeAnyRule))
                .isInstanceOf(PriceRuleNotFoundException.class)
                .hasMessageContaining("tb_price_rules");
    }
}
