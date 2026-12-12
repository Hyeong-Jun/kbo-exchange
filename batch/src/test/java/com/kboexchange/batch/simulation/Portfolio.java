package com.kboexchange.batch.simulation;

import java.util.List;

/**
 * 전략 하나의 자금과 보유. 모든 값은 P(정수).
 *
 * <p>보존 법칙: 총자산(거래 현금 + 쌓아 둔 배당 + 평가액) = 시작 자금 + 받은 배당 합계 + 가격 손익 합계.
 * 사고팔기는 지금 가격으로 현금과 평가액을 맞바꾸므로 총자산을 바꾸지 않는다. {@link #checkConservation}이 확인한다.
 */
final class Portfolio {

    private final Strategy strategy;
    private final long initialCash;
    private final long[] shares = new long[SeasonModel.TEAMS];
    /** 사고파는 데 쓰는 현금. 배당 재투자 전략은 배당도 여기로 들어온다. */
    private long cash;
    /** 재투자하지 않는 전략이 받은 배당. 사는 데 쓰지 않는다. */
    private long idleDividends;
    private long dividends;
    private long pricePnl;

    Portfolio(Strategy strategy, long initialCash) {
        this.strategy = strategy;
        this.initialCash = initialCash;
        this.cash = initialCash;
    }

    Strategy strategy() {
        return strategy;
    }

    long initialCash() {
        return initialCash;
    }

    long shares(int team) {
        return shares[team];
    }

    long cash() {
        return cash;
    }

    long dividends() {
        return dividends;
    }

    long pricePnl() {
        return pricePnl;
    }

    /** 한 구단 가격이 바뀌었다. 들고 있으면 가격 손익에 더한다. */
    void onPriceChange(int team, long before, long after) {
        pricePnl += shares[team] * (after - before);
    }

    /** 이긴 구단의 주당 배당. 들고 있는 주식 수만큼 받는다. */
    void onDividend(int team, long perShare) {
        long amount = shares[team] * perShare;
        dividends += amount;
        if (strategy.reinvestsDividends()) {
            cash += amount;
        } else {
            idleDividends += amount;
        }
    }

    void buy(int team, long quantity, long price) {
        long cost = quantity * price;
        if (quantity < 0 || cost > cash) {
            throw new IllegalStateException("살 수 없다: " + strategy + " 구단 " + team + " " + quantity + "주");
        }
        cash -= cost;
        shares[team] += quantity;
    }

    void sellAll(long[] prices) {
        for (int t = 0; t < shares.length; t++) {
            cash += shares[t] * prices[t];
            shares[t] = 0;
        }
    }

    /**
     * 구단들에 같은 금액씩 산다. 먼저 현금 ÷ 구단 수만큼 주 단위로 사고, 남은 현금으로 평가액이 가장 작은 구단부터
     * 살 수 있는 동안 1주씩 더 산다(같으면 구단 번호 순).
     */
    void buyEqually(List<Integer> teams, long[] prices) {
        long each = cash / teams.size();
        for (int team : teams) {
            buy(team, each / prices[team], prices[team]);
        }
        while (true) {
            int pick = -1;
            for (int team : teams) {
                if (prices[team] > cash) {
                    continue;
                }
                if (pick < 0 || shares[team] * prices[team] < shares[pick] * prices[pick]) {
                    pick = team;
                }
            }
            if (pick < 0) {
                return;
            }
            buy(pick, 1, prices[pick]);
        }
    }

    long holdingsValue(long[] prices) {
        long value = 0;
        for (int t = 0; t < shares.length; t++) {
            value += shares[t] * prices[t];
        }
        return value;
    }

    long total(long[] prices) {
        return cash + idleDividends + holdingsValue(prices);
    }

    /** 총자산 = 시작 자금 + 배당 + 가격 손익. 어긋나면 예외. */
    void checkConservation(long[] prices) {
        long total = total(prices);
        long expected = initialCash + dividends + pricePnl;
        if (total != expected || cash < 0) {
            throw new IllegalStateException("보존 법칙 위반: " + strategy + " 총자산 " + total + ", 기대 " + expected
                    + ", 현금 " + cash);
        }
    }
}
