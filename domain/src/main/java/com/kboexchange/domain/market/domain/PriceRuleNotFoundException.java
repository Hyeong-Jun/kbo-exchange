package com.kboexchange.domain.market.domain;

import java.time.LocalDate;

/** 경기일에 유효한 가격 규칙 행이 하나도 없을 때. 설정 테이블이 비었거나 적용 시작일이 모두 미래인 경우다. */
public class PriceRuleNotFoundException extends RuntimeException {

    private final LocalDate gameDate;

    public PriceRuleNotFoundException(LocalDate gameDate) {
        super("경기일 " + gameDate + "에 유효한 가격 규칙이 없습니다. tb_price_rules를 확인하세요.");
        this.gameDate = gameDate;
    }

    public LocalDate getGameDate() {
        return gameDate;
    }
}
