package com.kboexchange.batch.simulation;

import com.kboexchange.batch.simulation.SeasonSimulator.SeasonRun;
import com.kboexchange.batch.simulation.SeasonSimulator.StrategySeason;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 시즌 시뮬레이터. 스프링·DB 없이 돈다. */
class SeasonSimulatorTest {

    private static final SimulationConfig SMALL = new SimulationConfig(20, 7L,
            List.of(new BigDecimal("0.5"), new BigDecimal("0.1")), Path.of("unused.md"));

    @Test
    @DisplayName("같은 시드로 20시즌을 두 번 돌리면 결과와 보고서가 글자까지 같다. 시드가 다르면 다르다")
    void deterministic() {
        SeasonSimulator.Result first = SeasonSimulator.run(SMALL);
        SeasonSimulator.Result second = SeasonSimulator.run(SMALL);

        assertThat(second.rates()).isEqualTo(first.rates());
        assertThat(SimulationReport.markdown(second)).isEqualTo(SimulationReport.markdown(first));
        SeasonSimulator.Result other = SeasonSimulator.run(
                new SimulationConfig(20, 8L, SMALL.dividendPcts(), SMALL.out()));
        assertThat(other.rates()).isNotEqualTo(first.rates());
    }

    @Test
    @DisplayName("보존 법칙: 모든 시즌·전략에서 시즌 끝 총자산 = 시작 자금 + 배당 + 가격 손익. 현금만은 수익률 0")
    void conservationAndCash() {
        SeasonSimulator.Result result = SeasonSimulator.run(SMALL); // 날마다 checkConservation 이 돈다

        for (SeasonSimulator.RateResult rate : result.rates()) {
            assertThat(rate.seasons()).hasSize(20);
            for (SeasonRun run : rate.seasons()) {
                for (StrategySeason s : run.strategies().values()) {
                    assertThat(s.finalTotal()).isEqualTo(SeasonSimulator.INITIAL_CASH + s.dividends() + s.pricePnl());
                }
                StrategySeason cash = run.strategies().get(Strategy.CASH);
                assertThat(cash.finalTotal()).isEqualTo(SeasonSimulator.INITIAL_CASH);
                assertThat(cash.returnPct()).isZero();
                assertThat(run.strategies().get(Strategy.EQUAL_HOLD).dividends()).isPositive();
            }
        }
    }

    @Test
    @DisplayName("배당률만 바꾸면 경기 결과는 같아 구단 승률이 같고, 배당률이 높을수록 균등 보유의 배당이 크다")
    void sameSeasonAcrossRates() {
        SeasonSimulator.Result result = SeasonSimulator.run(SMALL);
        List<SeasonRun> high = result.rates().get(0).seasons();
        List<SeasonRun> low = result.rates().get(1).seasons();

        for (int i = 0; i < high.size(); i++) {
            for (int t = 0; t < SeasonModel.TEAMS; t++) {
                assertThat(high.get(i).teams().get(t).winPct()).isEqualTo(low.get(i).teams().get(t).winPct());
            }
            assertThat(high.get(i).strategies().get(Strategy.EQUAL_HOLD).dividends())
                    .isGreaterThan(low.get(i).strategies().get(Strategy.EQUAL_HOLD).dividends());
        }
    }

    @Test
    @DisplayName("일정: 144일, 하루 5경기, 구단은 하루 1경기, 구단마다 144경기, 상대마다 16경기(홈 8·원정 8)")
    void schedule() {
        SeasonModel.Season season = SeasonModel.generate(new SplittableRandom(1));

        assertThat(season.days()).hasSize(144);
        int[] games = new int[SeasonModel.TEAMS];
        int[] home = new int[SeasonModel.TEAMS];
        Map<String, Integer> pairHome = new HashMap<>();
        for (List<SeasonModel.Game> day : season.days()) {
            assertThat(day).hasSize(5);
            assertThat(day.stream().flatMap(g -> java.util.stream.Stream.of(g.home(), g.away())).distinct().count())
                    .isEqualTo(10);
            for (SeasonModel.Game g : day) {
                games[g.home()]++;
                games[g.away()]++;
                home[g.home()]++;
                pairHome.merge(g.home() + ">" + g.away(), 1, Integer::sum);
            }
        }
        assertThat(games).containsOnly(144);
        assertThat(home).containsOnly(72);
        assertThat(pairHome).hasSize(90).allSatisfy((pair, count) -> assertThat(count).isEqualTo(8));
    }

    @Test
    @DisplayName("인자: 기본값과 --이름=값. 모르는 인자는 거절한다")
    void parsesArguments() {
        SimulationConfig defaults = SimulationConfig.parse();
        assertThat(defaults.seasons()).isEqualTo(2000);
        assertThat(defaults.dividendPcts()).extracting(BigDecimal::toPlainString)
                .containsExactly("0.5", "0.3", "0.2", "0.1");

        SimulationConfig custom = SimulationConfig.parse("--seasons=50", "--seed=3", "--dividends=0.4, 0.25");
        assertThat(custom.seasons()).isEqualTo(50);
        assertThat(custom.seed()).isEqualTo(3L);
        assertThat(custom.dividendPcts()).extracting(BigDecimal::toPlainString).containsExactly("0.4", "0.25");
        assertThatThrownBy(() -> SimulationConfig.parse("--season=5")).isInstanceOf(IllegalArgumentException.class);
    }
}
