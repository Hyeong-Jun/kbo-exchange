package com.kboexchange.batch.simulation;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * 시뮬레이터 실행 설정. 인자 예: --seasons=2000 --seed=20261212 --dividends=0.5,0.3,0.2,0.1 --out=build/simulation/report.md
 *
 * @param seasons      시즌 수
 * @param seed         시드. 같으면 결과가 매번 같다
 * @param dividendPcts 비교할 배당률(%) 목록
 * @param out          보고서 파일(작업 폴더 기준)
 */
record SimulationConfig(int seasons, long seed, List<BigDecimal> dividendPcts, Path out) {

    static final int DEFAULT_SEASONS = 2000;
    static final long DEFAULT_SEED = 20261212L;
    static final List<BigDecimal> DEFAULT_DIVIDENDS = List.of(
            new BigDecimal("0.5"), new BigDecimal("0.3"), new BigDecimal("0.2"), new BigDecimal("0.1"));
    static final Path DEFAULT_OUT = Path.of("build", "simulation", "report.md");

    SimulationConfig {
        if (seasons < 1) {
            throw new IllegalArgumentException("시즌 수는 1 이상이어야 한다: " + seasons);
        }
        if (dividendPcts == null || dividendPcts.isEmpty()) {
            throw new IllegalArgumentException("배당률을 하나 이상 줘야 한다");
        }
        dividendPcts = List.copyOf(dividendPcts);
    }

    static SimulationConfig defaults() {
        return new SimulationConfig(DEFAULT_SEASONS, DEFAULT_SEED, DEFAULT_DIVIDENDS, DEFAULT_OUT);
    }

    /** --이름=값 인자를 읽는다. 없는 것은 기본값. */
    static SimulationConfig parse(String... args) {
        int seasons = DEFAULT_SEASONS;
        long seed = DEFAULT_SEED;
        List<BigDecimal> dividends = DEFAULT_DIVIDENDS;
        Path out = DEFAULT_OUT;
        for (String arg : args) {
            String[] kv = arg.split("=", 2);
            if (kv.length != 2) {
                throw new IllegalArgumentException("인자는 --이름=값 모양이어야 한다: " + arg);
            }
            switch (kv[0]) {
                case "--seasons" -> seasons = Integer.parseInt(kv[1].trim());
                case "--seed" -> seed = Long.parseLong(kv[1].trim());
                case "--dividends" -> dividends = Arrays.stream(kv[1].split(","))
                        .map(String::trim).filter(s -> !s.isEmpty()).map(BigDecimal::new).toList();
                case "--out" -> out = Path.of(kv[1].trim());
                default -> throw new IllegalArgumentException(
                        "모르는 인자: " + kv[0] + " (--seasons, --seed, --dividends, --out)");
            }
        }
        return new SimulationConfig(seasons, seed, dividends, out);
    }
}
