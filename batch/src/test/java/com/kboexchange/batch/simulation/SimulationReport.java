package com.kboexchange.batch.simulation;

import com.kboexchange.batch.simulation.SeasonSimulator.RateResult;
import com.kboexchange.batch.simulation.SeasonSimulator.SeasonRun;
import com.kboexchange.batch.simulation.SeasonSimulator.StrategySeason;
import com.kboexchange.batch.simulation.SeasonSimulator.TeamSeason;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;

/** 시뮬레이터 결과를 마크다운 보고서로 만든다. 같은 결과면 같은 글자가 나온다. */
final class SimulationReport {

    static final double EVEN_MIN = 0.490;
    static final double EVEN_MAX = 0.510;

    /** 승률 구간(아래 끝 포함, 위 끝 제외). 마지막 구간은 위 끝이 없다. */
    private static final double[] BUCKET_EDGES = {0.0, 0.400, 0.450, 0.490, 0.510, 0.550, 0.600, 1.01};
    private static final String[] BUCKET_LABELS = {
            ".400 미만", ".400~.450", ".450~.490", ".490~.510", ".510~.550", ".550~.600", ".600 이상"};

    private SimulationReport() {
    }

    static String markdown(SeasonSimulator.Result result) {
        SimulationConfig config = result.config();
        StringBuilder md = new StringBuilder();
        md.append("# 시즌 시뮬레이터 보고서\n\n");
        md.append("`.\\gradlew.bat :batch:simulateSeason`이 만든다(batch 테스트 소스 `com.kboexchange.batch.simulation`). ")
                .append("시드가 같으면 결과가 같다.\n\n");
        md.append("- 시즌 수 ").append(String.format(Locale.ROOT, "%,d", config.seasons()))
                .append(", 시드 ").append(config.seed())
                .append(", 배당률 ").append(config.dividendPcts().stream().map(p -> p.toPlainString() + "%")
                        .collect(Collectors.joining(", "))).append('\n');
        md.append("- 가격 규칙(V1 초안): 승리 ").append(SeasonSimulator.WIN_CHANGE_PCT.toPlainString())
                .append("%, 점수 차 ").append(SeasonSimulator.MARGIN_THRESHOLD_RUNS).append("점부터 1점당 +")
                .append(SeasonSimulator.MARGIN_STEP_PCT.toPlainString()).append("%p, 최대 ")
                .append(SeasonSimulator.MAX_CHANGE_PCT.toPlainString())
                .append("%. 계산은 실제 정산과 같은 `PriceChangeCalculator`(기준가 1P 미만 반올림, 주당 배당 1P 미만 버림)\n");
        md.append("- 개막가 ").append(String.format(Locale.ROOT, "%,d", SeasonSimulator.OPENING_PRICE))
                .append("P, 시작 자금 ").append(String.format(Locale.ROOT, "%,d", SeasonSimulator.INITIAL_CASH))
                .append("P, 1주 단위, 수수료 없음\n\n");

        summary(md, result.rates());
        for (RateResult rate : result.rates()) {
            rateSection(md, rate);
        }
        assumptions(md);
        return md.toString();
    }

    private static void summary(StringBuilder md, List<RateResult> rates) {
        md.append("## 요약 (전략별 평균 시즌 수익률)\n\n");
        md.append("| 배당률 |");
        for (Strategy s : Strategy.values()) {
            md.append(' ').append(s.label()).append(" |");
        }
        md.append(" 5할 구단 가격 변화 | 5할 구단 1주 배당 합계 |\n");
        md.append("| ---: |").append(" ---: |".repeat(Strategy.values().length)).append(" ---: | ---: |\n");
        for (RateResult rate : rates) {
            md.append("| ").append(rate.dividendPct().toPlainString()).append("% |");
            for (Strategy s : Strategy.values()) {
                md.append(' ').append(pct(mean(rate.seasons(), s, StrategySeason::returnPct))).append(" |");
            }
            Even even = even(rate.seasons());
            md.append(' ').append(pct(even.priceChange())).append(" | ").append(pct(even.dividendSum())).append(" |\n");
        }
        md.append('\n');
    }

    private static void rateSection(StringBuilder md, RateResult rate) {
        List<SeasonRun> seasons = rate.seasons();
        Map<Strategy, Double> firsts = firstPlaceShares(seasons);
        md.append("## 배당률 ").append(rate.dividendPct().toPlainString()).append("%\n\n");
        md.append("| 전략 | 평균 | 중앙값 | 10% | 90% | 배당 %p | 가격 %p | 배당 비중 | 리그 1위 |\n");
        md.append("| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |\n");
        for (Strategy s : Strategy.values()) {
            double[] returns = sorted(seasons, s, StrategySeason::returnPct);
            double meanReturn = mean(seasons, s, StrategySeason::returnPct);
            double meanDividend = mean(seasons, s, StrategySeason::dividendPct);
            double meanPrice = mean(seasons, s, StrategySeason::pricePct);
            String share = meanReturn > 0 ? String.format(Locale.ROOT, "%.0f%%", meanDividend / meanReturn * 100) : "—";
            md.append("| ").append(s.label()).append(" (`").append(s.name()).append("`) | ")
                    .append(pct(meanReturn)).append(" | ")
                    .append(pct(percentile(returns, 0.5))).append(" | ")
                    .append(pct(percentile(returns, 0.1))).append(" | ")
                    .append(pct(percentile(returns, 0.9))).append(" | ")
                    .append(pp(meanDividend)).append(" | ")
                    .append(pp(meanPrice)).append(" | ")
                    .append(share).append(" | ")
                    .append(String.format(Locale.ROOT, "%.1f%%", firsts.get(s) * 100)).append(" |\n");
        }
        Even even = even(seasons);
        md.append('\n').append("5할 구단(시즌 승률 .490~.510, ").append(String.format(Locale.ROOT, "%,d", even.count()))
                .append("구단·시즌): 시즌 가격 변화 평균 ").append(pct(even.priceChange()))
                .append(", 1주를 시즌 내내 들었을 때 배당 합계 평균 ").append(pct(even.dividendSum()))
                .append("(개막가 대비).\n\n");

        md.append("| 구단 시즌 승률 | 구단·시즌 수 | 가격 변화 평균 | 1주 배당 합계 평균 | 합계 |\n");
        md.append("| --- | ---: | ---: | ---: | ---: |\n");
        for (int b = 0; b < BUCKET_LABELS.length; b++) {
            double lo = BUCKET_EDGES[b];
            double hi = BUCKET_EDGES[b + 1];
            List<TeamSeason> teams = seasons.stream().flatMap(r -> r.teams().stream())
                    .filter(t -> t.winPct() >= lo && t.winPct() < hi)
                    .toList();
            if (teams.isEmpty()) {
                md.append("| ").append(BUCKET_LABELS[b]).append(" | 0 | — | — | — |\n");
                continue;
            }
            double price = teams.stream().mapToDouble(SimulationReport::priceChangePct).average().orElse(0);
            double dividend = teams.stream().mapToDouble(SimulationReport::dividendSumPct).average().orElse(0);
            md.append("| ").append(BUCKET_LABELS[b]).append(" | ")
                    .append(String.format(Locale.ROOT, "%,d", teams.size())).append(" | ")
                    .append(pct(price)).append(" | ").append(pct(dividend)).append(" | ")
                    .append(pct(price + dividend)).append(" |\n");
        }
        md.append('\n');
    }

    private static void assumptions(StringBuilder md) {
        md.append("## 가정\n\n");
        md.append("- 구단 실력(평균 상대 승률): 시즌마다 평균 .500, 표준편차 .06 정규분포로 뽑아 평균을 .500에 맞추고 .300~.700으로 자른다. 홈 이점은 없다.\n");
        md.append("- 경기 승률: log5, P(A가 B를 이김) = a(1−b) ÷ (a(1−b) + b(1−a)).\n");
        md.append("- 무승부 1.5%(실력과 상관없음, 같은 점수 0~6점).\n");
        md.append("- 점수 차: 1점 28%, 2점 18%, 3점 14%, 4점 11%, 5점 8%, 6점 이상 21%(6점 7%, 7점 5%, 8점 3.5%, 9점 2.5%, 10점 3%로 나눴다. ")
                .append("8점부터는 최대 변동 4%라 결과가 같다). 진 팀 점수는 0~5점 균등.\n");
        md.append("- 일정: 원형 라운드로빈 9라운드 × 16번 = 144일. 하루 5경기, 구단은 하루 1경기, 상대마다 16경기(홈 8·원정 8). ")
                .append("사이클마다 라운드 순서를 섞는다. 우천 취소, 더블헤더, 서스펜디드, 포스트시즌은 없다.\n");
        md.append("- 거래: 그날 경기가 모두 정산된 뒤 그 기준가로만 한다. 첫 매수는 개막 전 10,000P. 1주 단위, 수수료 없음.\n");
        md.append("- 배당: `EQUAL_HOLD_REINVEST`만 7일마다 다시 산다. 나머지 전략은 배당을 현금으로 따로 쌓고 다시 사지 않는다")
                .append("(`MOMENTUM_TOP3`도 갈아탈 때 판 돈만 쓴다).\n");
        md.append("- 시즌 끝 총자산 = 현금 + 받은 배당 + 시즌 끝 기준가로 잰 평가액. 수익률 = (총자산 − 1,000,000) ÷ 1,000,000.\n");
        md.append("- 배당 %p·가격 %p: 수익률을 배당과 가격 손익으로 나눈 평균(더하면 평균 수익률). ")
                .append("배당 비중 = 평균 배당 ÷ 평균 수익률(수익률이 0 이하면 —).\n");
        md.append("- 리그 1위: 6개 전략이 한 리그에서 겨룰 때 시즌 끝 총자산이 가장 큰 비율(같으면 나눠 센다).\n");
        md.append("- 5할 구단·승률 구간: 시즌 승률(무승부 제외)로 나눈다. 가격 변화 = 시즌 끝 기준가 ÷ 10,000 − 1, ")
                .append("1주 배당 합계 = 그 구단 1주를 시즌 내내 들었을 때 받은 배당 ÷ 10,000.\n");
        md.append("\n전략\n\n");
        for (Strategy s : Strategy.values()) {
            md.append("- `").append(s.name()).append("` ").append(s.label()).append(": ").append(s.description())
                    .append('\n');
        }
    }

    private record Even(int count, double priceChange, double dividendSum) {
    }

    private static Even even(List<SeasonRun> seasons) {
        List<TeamSeason> teams = seasons.stream().flatMap(r -> r.teams().stream())
                .filter(t -> t.winPct() >= EVEN_MIN && t.winPct() <= EVEN_MAX)
                .toList();
        double price = teams.stream().mapToDouble(SimulationReport::priceChangePct).average().orElse(0);
        double dividend = teams.stream().mapToDouble(SimulationReport::dividendSumPct).average().orElse(0);
        return new Even(teams.size(), price, dividend);
    }

    private static double priceChangePct(TeamSeason team) {
        return (team.finalPrice() - SeasonSimulator.OPENING_PRICE) * 100.0 / SeasonSimulator.OPENING_PRICE;
    }

    private static double dividendSumPct(TeamSeason team) {
        return team.dividendPerShareSum() * 100.0 / SeasonSimulator.OPENING_PRICE;
    }

    /** 전략마다 시즌 1위 비율. 같은 총자산이 여럿이면 나눠 센다. */
    static Map<Strategy, Double> firstPlaceShares(List<SeasonRun> seasons) {
        Map<Strategy, Double> shares = new EnumMap<>(Strategy.class);
        for (Strategy s : Strategy.values()) {
            shares.put(s, 0.0);
        }
        for (SeasonRun run : seasons) {
            long best = run.strategies().values().stream().mapToLong(StrategySeason::finalTotal).max().orElseThrow();
            List<Strategy> winners = run.strategies().entrySet().stream()
                    .filter(e -> e.getValue().finalTotal() == best).map(Map.Entry::getKey).toList();
            for (Strategy s : winners) {
                shares.merge(s, 1.0 / winners.size(), Double::sum);
            }
        }
        shares.replaceAll((s, v) -> v / seasons.size());
        return shares;
    }

    private static double mean(List<SeasonRun> seasons, Strategy s, ToDoubleFunction<StrategySeason> metric) {
        return seasons.stream().mapToDouble(r -> metric.applyAsDouble(r.strategies().get(s))).average().orElse(0);
    }

    private static double[] sorted(List<SeasonRun> seasons, Strategy s, ToDoubleFunction<StrategySeason> metric) {
        double[] values = seasons.stream().mapToDouble(r -> metric.applyAsDouble(r.strategies().get(s))).toArray();
        Arrays.sort(values);
        return values;
    }

    /** 선형 보간 분위수. sorted 는 오름차순. */
    static double percentile(double[] sorted, double q) {
        if (sorted.length == 1) {
            return sorted[0];
        }
        double pos = q * (sorted.length - 1);
        int lo = (int) Math.floor(pos);
        int hi = (int) Math.ceil(pos);
        return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo);
    }

    private static String pct(double value) {
        return signed(value) + "%";
    }

    private static String pp(double value) {
        return signed(value) + "%p";
    }

    private static String signed(double value) {
        double rounded = Math.round(value * 10) / 10.0;
        if (rounded == 0) {
            return "0.0";
        }
        return String.format(Locale.ROOT, "%+.1f", rounded);
    }
}
