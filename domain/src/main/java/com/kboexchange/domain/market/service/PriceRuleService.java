package com.kboexchange.domain.market.service;

import com.kboexchange.domain.market.domain.PriceRule;
import com.kboexchange.domain.market.domain.PriceRuleNotFoundException;
import com.kboexchange.domain.market.repository.PriceRuleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;

/**
 * 가격 규칙 조회. 수치(2%, 0.3%p, 최대 4%, 배당 0.2%, 1,000,000P)는 코드 상수로 두지 않고 여기서 읽는다.
 */
@Service
@Transactional(readOnly = true)
public class PriceRuleService {

    private final PriceRuleRepository priceRuleRepository;

    public PriceRuleService(PriceRuleRepository priceRuleRepository) {
        this.priceRuleRepository = priceRuleRepository;
    }

    /**
     * 경기일에 유효한 규칙을 돌려준다.
     *
     * @param gameDateKst 경기일. 한국 시간으로 나눈 날짜다(시각은 UTC로 저장하지만 날짜는 한국 기준).
     * @throws PriceRuleNotFoundException 유효한 행이 없을 때
     */
    public PriceRule ruleFor(LocalDate gameDateKst) {
        return priceRuleRepository
                .findFirstByEffectiveFromLessThanEqualOrderByEffectiveFromDesc(gameDateKst)
                .orElseThrow(() -> new PriceRuleNotFoundException(gameDateKst));
    }
}
