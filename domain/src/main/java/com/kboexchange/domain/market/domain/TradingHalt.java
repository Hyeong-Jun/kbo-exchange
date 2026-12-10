package com.kboexchange.domain.market.domain;

/**
 * 한 구단의 거래 마감 판정 결과.
 *
 * @param halted 지금 주문을 거절해야 하는지
 * @param reason 정지 이유. 열려 있으면 null
 */
public record TradingHalt(boolean halted, HaltReason reason) {

    public static final TradingHalt OPEN = new TradingHalt(false, null);

    public static TradingHalt of(HaltReason reason) {
        return new TradingHalt(true, reason);
    }
}
