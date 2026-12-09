package com.kboexchange.domain.market.repository;

import com.kboexchange.domain.market.domain.PriceRule;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;

public interface PriceRuleRepository extends JpaRepository<PriceRule, Long> {

    /** 주어진 날짜(한국 날짜)에 유효한 규칙. 적용 시작일이 그 날짜 이하인 행 중 가장 최근 것. */
    Optional<PriceRule> findFirstByEffectiveFromLessThanEqualOrderByEffectiveFromDesc(LocalDate date);
}
