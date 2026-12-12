package com.kboexchange.batch.collector;

import com.kboexchange.batch.collector.port.SourceGame;
import com.kboexchange.batch.collector.service.GameCollector;
import com.kboexchange.batch.settlement.SettlementJob;
import com.kboexchange.batch.support.TestGames;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.PostseasonRound;
import com.kboexchange.domain.market.service.TradingHaltService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 경기 수집기의 공통 규칙(docs/api/settlement.md '경기 결과 수집 포트')을 가짜 출처로 확인한다.
 * 시범경기·개막일, 구단 매핑, 서스펜디드 보호, 정산된 경기, 수집 → 정산 잡 흐름.
 * 2026 시즌 행(V6)의 개막일은 테스트마다 넣고 끝나면 다시 비운다.
 */
@SpringBootTest(properties = "app.collector.source=" + FakeGameResultSource.NAME)
@ActiveProfiles("test")
class GameCollectorTest {

    private static final long LG = 1;
    private static final LocalDate OPENING = LocalDate.of(2026, 3, 28);

    @Autowired
    private GameCollector collector;
    @Autowired
    private FakeGameResultSource source;
    @Autowired
    private SettlementJob settlementJob;
    @Autowired
    private TradingHaltService haltService;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;

    private TestGames games;
    private final Set<Integer> insertedSeasons = new HashSet<>();

    @BeforeEach
    void setUp() {
        games = new TestGames(jdbc);
        jdbc.sql("UPDATE tb_seasons SET opening_date = NULL WHERE season_year = 2026").update();
    }

    @AfterEach
    void cleanUp() {
        source.set();
        games.cleanUpSource(FakeGameResultSource.NAME);
        jdbc.sql("DELETE FROM tb_ops_alerts WHERE alert_type = 'SEASON_OPENING_MISSING'").update();
        jdbc.sql("UPDATE tb_seasons SET opening_date = NULL WHERE season_year = 2026").update();
        for (Integer year : insertedSeasons) {
            jdbc.sql("DELETE FROM tb_seasons WHERE season_year = :y").param("y", year).update();
        }
        insertedSeasons.clear();
    }

    private void openSeason(LocalDate openingDate) {
        int year = openingDate.getYear();
        boolean exists = jdbc.sql("SELECT COUNT(*) FROM tb_seasons WHERE season_year = :y").param("y", year)
                .query(Long.class).single() > 0;
        if (!exists) {
            insertedSeasons.add(year);
        }
        jdbc.sql("""
                        INSERT INTO tb_seasons (season_year, opening_date, created_at, updated_at)
                        VALUES (:y, :d, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                        ON DUPLICATE KEY UPDATE opening_date = VALUES(opening_date)""")
                .param("y", year).param("d", openingDate).update();
    }

    private static Instant kst(LocalDate date, int hour, int minute) {
        return ZonedDateTime.of(date.atTime(hour, minute), KoreaTime.KST).toInstant();
    }

    private static SourceGame regular(String id, String home, String away, Instant startsAt, GameStatus status,
                                      Integer homeScore, Integer awayScore) {
        return new SourceGame(id, SourceGame.Type.REGULAR, null, home, away, 0, startsAt, status, homeScore, awayScore);
    }

    private Map<String, Object> stored(String sourceGameId) {
        return games.bySource(FakeGameResultSource.NAME, sourceGameId);
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    @Test
    @DisplayName("시즌 개막일이 없으면 그 시즌 경기를 하나도 저장하지 않고, 운영자 알림은 시즌마다 1번만 만든다")
    void noOpeningDateSavesNothingAndAlertsOnce() {
        source.set(regular("g-1", "LG", "OB", kst(LocalDate.of(2026, 4, 5), 18, 30), GameStatus.SCHEDULED, null, null),
                regular("g-2", "SSG", "KT", kst(LocalDate.of(2026, 4, 5), 18, 30), GameStatus.SCHEDULED, null, null));
        Instant now = clock.instant();

        GameCollector.Result first = collector.collect(LocalDate.of(2026, 4, 5), LocalDate.of(2026, 4, 5), now);
        collector.collect(LocalDate.of(2026, 4, 5), LocalDate.of(2026, 4, 5), now);

        assertThat(first.created()).isZero();
        assertThat(first.ignored()).isEqualTo(2);
        assertThat(stored("g-1")).isNull();
        assertThat(count("SELECT COUNT(*) FROM tb_ops_alerts WHERE dedup_key = 'SEASON_OPENING_MISSING:2026'"))
                .isEqualTo(1);
        String message = jdbc.sql("SELECT message FROM tb_ops_alerts WHERE dedup_key = 'SEASON_OPENING_MISSING:2026'")
                .query(String.class).single();
        assertThat(message).contains("2026").contains("INSERT INTO tb_seasons");
    }

    @Test
    @DisplayName("개막일보다 앞선 경기는 출처가 정규시즌이라고 줘도 시범경기로 보고 저장하지 않는다. 개막일부터 저장한다")
    void gamesBeforeOpeningAreExhibition() {
        openSeason(OPENING);
        source.set(regular("pre", "LG", "OB", kst(OPENING.minusDays(1), 13, 0), GameStatus.FINAL, 3, 1),
                regular("open", "LG", "OB", kst(OPENING, 14, 0), GameStatus.SCHEDULED, null, null),
                new SourceGame("exh", SourceGame.Type.EXHIBITION, null, "SSG", "KT", 0, kst(OPENING.plusDays(1), 13, 0),
                        GameStatus.SCHEDULED, null, null),
                new SourceGame("ks", SourceGame.Type.POSTSEASON, PostseasonRound.KOREAN_SERIES, "KIA", "SS", 0,
                        kst(LocalDate.of(2026, 10, 25), 14, 0), GameStatus.SCHEDULED, null, null));

        GameCollector.Result result = collector.collect(OPENING.minusDays(1), OPENING.plusDays(1), clock.instant());

        assertThat(result.created()).isEqualTo(2);
        assertThat(stored("pre")).isNull();
        assertThat(stored("exh")).isNull();
        Map<String, Object> open = stored("open");
        assertThat(open).containsEntry("game_type", "REGULAR").containsEntry("status", "SCHEDULED");
        assertThat(open.get("game_date").toString()).isEqualTo("2026-03-28");
        assertThat(open.get("postseason_round")).isNull();
        assertThat(stored("ks")).containsEntry("game_type", "POSTSEASON").containsEntry("postseason_round", "KOREAN_SERIES");
        assertThat(count("SELECT COUNT(*) FROM tb_ops_alerts WHERE alert_type = 'SEASON_OPENING_MISSING'")).isZero();
    }

    @Test
    @DisplayName("tb_teams.code 로 매핑되지 않는 구단이 있는 경기(올스타전 등)는 저장하지 않고 나머지는 저장한다")
    void unmappedTeamsAreSkipped() {
        openSeason(OPENING);
        source.set(regular("allstar", "EAST", "WEST", kst(LocalDate.of(2026, 7, 11), 18, 0), GameStatus.SCHEDULED,
                        null, null),
                regular("normal", "HH", "WO", kst(LocalDate.of(2026, 7, 12), 18, 0), GameStatus.SCHEDULED, null, null));

        GameCollector.Result result = collector.collect(LocalDate.of(2026, 7, 11), LocalDate.of(2026, 7, 12),
                clock.instant());

        assertThat(result.created()).isEqualTo(1);
        assertThat(result.ignored()).isEqualTo(1);
        assertThat(stored("allstar")).isNull();
        assertThat(stored("normal")).isNotNull();
    }

    @Test
    @DisplayName("서스펜디드 보호: 시작했던 경기가 다른 날로 옮겨지면 SUSPENDED 로 두고 점수를 지키며 거래를 막는다. "
            + "시작하지 않은 경기는 일반 일정 변경, 시작했던 경기의 노게임은 CANCELED")
    void suspendedProtection() {
        openSeason(OPENING);
        LocalDate day = LocalDate.of(2026, 4, 5);
        Instant now = clock.instant();
        source.set(regular("susp", "LG", "OB", kst(day, 18, 30), GameStatus.IN_PROGRESS, 3, 2),
                regular("rain", "SSG", "KT", kst(day, 18, 30), GameStatus.SCHEDULED, null, null),
                regular("flag", "HH", "WO", kst(day, 18, 30), GameStatus.IN_PROGRESS, 1, 1));
        collector.collect(day, day, now);
        assertThat(stored("susp")).containsEntry("status", "IN_PROGRESS");

        // 출처가 재개 일정을 예정(SCHEDULED)으로, 점수 없이 준다. 일반 일정 변경으로 보면 거래가 열린다.
        source.set(regular("susp", "LG", "OB", kst(day.plusDays(1), 17, 0), GameStatus.SCHEDULED, null, null),
                regular("rain", "SSG", "KT", kst(day.plusDays(2), 18, 30), GameStatus.SCHEDULED, null, null),
                regular("flag", "HH", "WO", kst(day, 18, 30), GameStatus.SUSPENDED, null, null));
        collector.collect(day, day.plusDays(2), now);

        Map<String, Object> susp = stored("susp");
        assertThat(susp).containsEntry("status", "SUSPENDED").containsEntry("home_score", 3).containsEntry("away_score", 2);
        assertThat(susp.get("game_date").toString()).isEqualTo("2026-04-06");
        assertThat(haltService.haltFor(LG, now).halted()).as("재개 경기 정산 전까지 거래 정지").isTrue();
        Map<String, Object> rain = stored("rain");
        assertThat(rain).containsEntry("status", "SCHEDULED");
        assertThat(rain.get("game_date").toString()).isEqualTo("2026-04-07");
        assertThat(stored("flag")).containsEntry("status", "SUSPENDED").containsEntry("home_score", 1);

        // 다음 주기에도 출처는 재개 일정을 예정으로 준다 → 중단을 그대로 둔다.
        collector.collect(day, day.plusDays(2), now);
        assertThat(stored("susp")).containsEntry("status", "SUSPENDED");

        // 재개 경기가 노게임이 됐다.
        source.set(regular("susp", "LG", "OB", kst(day.plusDays(1), 17, 0), GameStatus.CANCELED, null, null));
        collector.collect(day, day.plusDays(2), now);
        Map<String, Object> canceled = stored("susp");
        assertThat(canceled).containsEntry("status", "CANCELED");
        assertThat(canceled.get("home_score")).isNull();
        assertThat(haltService.haltFor(LG, now).halted()).isFalse();
    }

    @Test
    @DisplayName("수집 → 정산 잡: 종료 경기를 받아 FINAL 을 처음 본 시각을 final_at 으로 두고 정산한다. 정산 뒤 출처 값이 바뀌어도 고치지 않는다")
    void jobCollectsAndSettles() {
        Instant now = clock.instant();
        LocalDate today = KoreaTime.dateOf(now);
        openSeason(LocalDate.of(today.getYear(), 1, 1));
        source.set(regular("final", "LG", "OB", now.minus(Duration.ofHours(3)), GameStatus.FINAL, 5, 4));

        settlementJob.run();

        Map<String, Object> game = stored("final");
        assertThat(game).containsEntry("status", "FINAL");
        assertThat(game.get("final_at")).isNotNull();
        assertThat(game.get("settled_at")).isNotNull();
        Long gameId = (Long) game.get("id");
        assertThat(jdbc.sql("SELECT price FROM tb_team_prices WHERE game_id = :g AND team_id = :t")
                .param("g", gameId).param("t", LG).query(Long.class).single()).isEqualTo(10_200L);

        source.set(regular("final", "LG", "OB", now.minus(Duration.ofHours(3)), GameStatus.FINAL, 4, 5));
        settlementJob.run();
        assertThat(stored("final")).containsEntry("home_score", 5).containsEntry("away_score", 4);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_settlements WHERE game_id = :g").param("g", gameId)
                .query(Long.class).single()).isEqualTo(1);
    }
}
