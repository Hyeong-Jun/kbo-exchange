package com.kboexchange.batch.simulation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 시즌 시뮬레이터 실행. .\gradlew.bat :batch:simulateSeason
 * 인자는 --args="--seasons=2000 --seed=20261212 --dividends=0.5,0.3,0.2,0.1 --out=build/simulation/report.md".
 * 보고서를 파일(작업 폴더 batch/ 기준)과 표준 출력에 쓴다.
 */
public final class SeasonSimulatorMain {

    private SeasonSimulatorMain() {
    }

    public static void main(String[] args) throws IOException {
        SimulationConfig config = SimulationConfig.parse(args);
        long started = System.nanoTime();
        SeasonSimulator.Result result = SeasonSimulator.run(config);
        String report = SimulationReport.markdown(result);
        Path out = config.out().toAbsolutePath();
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        Files.writeString(out, report, StandardCharsets.UTF_8);
        System.out.println(report);
        System.out.printf("보고서: %s (%.1f초)%n", out, (System.nanoTime() - started) / 1e9);
    }
}
