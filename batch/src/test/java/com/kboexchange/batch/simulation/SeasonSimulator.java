package com.kboexchange.batch.simulation;

import com.kboexchange.domain.settlement.domain.PriceChangeCalculator;
import com.kboexchange.domain.settlement.domain.PriceRuleValues;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.stream.IntStream;

/**
 * 시즌 시뮬레이터(docs/api/settlement.md '시즌 시뮬레이터'). 스프링·DB 없이 실제 정산과 같은
 * {@link PriceChangeCalculator}로 가격과 배당을 계산해, 배당률마다 전략별 시즌 수익률을 모은다.
 *
 * <p>시즌마다 경기 결과를 한 번 만들고 배당률마다 같은 결과로 다시 계산한다(배당률끼리 비교가 공정하도록).
 * 시드가 같으면 결과가 매번 같다.
 */
final class SeasonSimulator {

    static final long OPENING_PRICE = 10_000;
    static final long INITIAL_CASH = 1_000_000;
    static final int REBALANCE_DAYS = 7;
    static final int RECENT_GAMES = 10;
    static final int MOMENTUM_TEAMS = 3;

    /** V1 초안 규칙 값(tb_price_rules). 배당률만 바꿔 가며 돌린다. */
    static final BigDecimal WIN_CHANGE_PCT = new BigDecimal("2.00");
    static final int MARGIN_THRESHOLD_RUNS = 2;
    static final BigDecimal MARGIN_STEP_PCT = new BigDecimal("0.30");
    static final BigDecimal MAX_CHANGE_PCT = new BigDecimal("4.00");

    /** 전략 하나의 시즌 끝 결과(P). */
    record StrategySeason(long finalTotal, long dividends, long pricePnl) {

        double returnPct() {
            return (finalTotal - INITIAL_CASH) * 100.0 / INITIAL_CASH;
        }

        double dividendPct() {
            return dividends * 100.0 / INITIAL_CASH;
        }

        double pricePct() {
            return pricePnl * 100.0 / INITIAL_CASH;
        }
    }

    /**
     * 구단 하나의 시즌 끝 결과.
     *
     * @param winPct              승률(무승부 제외, KBO 방식)
     * @param finalPrice          시즌 끝 기준가
     * @param dividendPerShareSum 1주를 시즌 내내 들었을 때 받은 배당 합계
     */
    record TeamSeason(double winPct, long finalPrice, long dividendPerShareSum) {
    }

    record SeasonRun(Map<Strategy, StrategySeason> strategies, List<TeamSeason> teams) {
    }

    record RateResult(BigDecimal dividendPct, List<SeasonRun> seasons) {
    }

    record Result(SimulationConfig config, List<RateResult> rates) {
    }

    private SeasonSimulator() {
    }

    static PriceRuleValues rule(BigDecimal dividendPct) {
        return new PriceRuleValues(WIN_CHANGE_PCT, MARGIN_THRESHOLD_RUNS, MARGIN_STEP_PCT, MAX_CHANGE_PCT, dividendPct);
    }

    static Result run(SimulationConfig config) {
        List<List<SeasonRun>> byRate = new ArrayList<>();
        for (int i = 0; i < config.dividendPcts().size(); i++) {
            byRate.add(new ArrayList<>(config.seasons()));
        }
        SplittableRandom root = new SplittableRandom(config.seed());
        for (int s = 0; s < config.seasons(); s++) {
            SeasonModel.Season season = SeasonModel.generate(root.split());
            for (int i = 0; i < config.dividendPcts().size(); i++) {
                byRate.get(i).add(simulate(season, config.dividendPcts().get(i)));
            }
        }
        List<RateResult> rates = new ArrayList<>();
        for (int i = 0; i < config.dividendPcts().size(); i++) {
            rates.add(new RateResult(config.dividendPcts().get(i), List.copyOf(byRate.get(i))));
        }
        return new Result(config, List.copyOf(rates));
    }

    /** 한 시즌을 한 배당률로 돌린다. 날마다 모든 전략의 보존 법칙을 확인한다. */
    static SeasonRun simulate(SeasonModel.Season season, BigDecimal dividendPct) {
        int teams = SeasonModel.TEAMS;
        PriceChangeCalculator calculator = new PriceChangeCalculator(rule(dividendPct));
        long[] prices = new long[teams];
        Arrays.fill(prices, OPENING_PRICE);
        Map<Strategy, Portfolio> portfolios = new EnumMap<>(Strategy.class);
        for (Strategy strategy : Strategy.values()) {
            portfolios.put(strategy, new Portfolio(strategy, INITIAL_CASH));
        }
        List<Integer> all = IntStream.range(0, teams).boxed().toList();

        // 개막 전(첫 정산 전) 매수. 모두 개막가 10,000P 로 산다.
        portfolios.get(Strategy.EQUAL_HOLD).buyEqually(all, prices);
        portfolios.get(Strategy.EQUAL_HOLD_REINVEST).buyEqually(all, prices);
        portfolios.get(Strategy.MOMENTUM_TOP3).buyEqually(all, prices);
        portfolios.get(Strategy.BEST_ORACLE).buyEqually(List.of(season.strongest()), prices);
        portfolios.get(Strategy.RANDOM_ONE).buyEqually(List.of(season.randomPick()), prices);

        TeamRecords records = new TeamRecords(teams);
        long[] dividendPerShareSum = new long[teams];
        List<SeasonModel.Game> dayGames;
        for (int d = 0; d < season.days().size(); d++) {
            dayGames = season.days().get(d);
            for (SeasonModel.Game game : dayGames) {
                int home = game.home();
                int away = game.away();
                PriceChangeCalculator.Outcome outcome =
                        calculator.outcome(prices[home], prices[away], game.homeScore(), game.awayScore());
                for (Portfolio p : portfolios.values()) {
                    p.onPriceChange(home, prices[home], outcome.homePriceAfter());
                    p.onPriceChange(away, prices[away], outcome.awayPriceAfter());
                }
                int winner = switch (outcome.winner()) {
                    case HOME -> home;
                    case AWAY -> away;
                    case DRAW -> -1;
                };
                if (winner >= 0) {
                    for (Portfolio p : portfolios.values()) {
                        p.onDividend(winner, outcome.dividendPerShare());
                    }
                    dividendPerShareSum[winner] += outcome.dividendPerShare();
                    records.win(winner);
                    records.loss(winner == home ? away : home);
                } else {
                    records.draw(home);
                    records.draw(away);
                }
                prices[home] = outcome.homePriceAfter();
                prices[away] = outcome.awayPriceAfter();
            }

            // 그날 경기가 모두 정산된 뒤에만 거래한다.
            int dayNo = d + 1;
            if (dayNo % REBALANCE_DAYS == 0 && dayNo < season.days().size()) {
                Portfolio momentum = portfolios.get(Strategy.MOMENTUM_TOP3);
                momentum.sellAll(prices);
                momentum.buyEqually(records.topRecent(MOMENTUM_TEAMS), prices);
                portfolios.get(Strategy.EQUAL_HOLD_REINVEST).buyEqually(all, prices);
            }
            for (Portfolio p : portfolios.values()) {
                p.checkConservation(prices);
            }
        }

        Map<Strategy, StrategySeason> strategies = new EnumMap<>(Strategy.class);
        for (Portfolio p : portfolios.values()) {
            strategies.put(p.strategy(), new StrategySeason(p.total(prices), p.dividends(), p.pricePnl()));
        }
        List<TeamSeason> teamSeasons = new ArrayList<>(teams);
        for (int t = 0; t < teams; t++) {
            teamSeasons.add(new TeamSeason(records.winPct(t), prices[t], dividendPerShareSum[t]));
        }
        return new SeasonRun(Collections.unmodifiableMap(strategies), List.copyOf(teamSeasons));
    }

    /** 구단 성적. 최근 경기는 구단마다 고리 버퍼로 둔다(승 1, 무 0.5, 패 0). */
    private static final class TeamRecords {

        private final int[] wins;
        private final int[] losses;
        private final int[] draws;
        private final double[][] recent;
        private final int[] played;

        TeamRecords(int teams) {
            wins = new int[teams];
            losses = new int[teams];
            draws = new int[teams];
            recent = new double[teams][RECENT_GAMES];
            played = new int[teams];
        }

        void win(int team) {
            wins[team]++;
            push(team, 1.0);
        }

        void loss(int team) {
            losses[team]++;
            push(team, 0.0);
        }

        void draw(int team) {
            draws[team]++;
            push(team, 0.5);
        }

        private void push(int team, double value) {
            recent[team][played[team] % RECENT_GAMES] = value;
            played[team]++;
        }

        double recentPct(int team) {
            int n = Math.min(played[team], RECENT_GAMES);
            if (n == 0) {
                return 0;
            }
            double sum = 0;
            for (int i = 0; i < n; i++) {
                sum += recent[team][i];
            }
            return sum / n;
        }

        double seasonPct(int team) {
            return played[team] == 0 ? 0 : (wins[team] + 0.5 * draws[team]) / played[team];
        }

        double winPct(int team) {
            int decided = wins[team] + losses[team];
            return decided == 0 ? 0 : (double) wins[team] / decided;
        }

        /** 최근 10경기 승률 상위 count 구단. 같으면 시즌 승률, 그다음 구단 번호. */
        List<Integer> topRecent(int count) {
            return IntStream.range(0, wins.length).boxed()
                    .sorted(Comparator.comparingDouble((Integer t) -> -recentPct(t))
                            .thenComparingDouble(t -> -seasonPct(t))
                            .thenComparingInt(t -> t))
                    .limit(count)
                    .toList();
        }
    }
}
