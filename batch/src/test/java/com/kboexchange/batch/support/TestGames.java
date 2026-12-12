package com.kboexchange.batch.support;

import com.kboexchange.domain.market.domain.GameStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * batch 테스트용 경기 행. tb_games 에 직접 넣고, 경기에 딸린 정산·가격·알림 행과 함께 지운다.
 * 수집기가 만든 경기(source=fake)도 {@link #cleanUpSource}로 지운다. 날짜는 지어낸 값이다.
 */
public class TestGames {

    private final JdbcClient jdbc;
    private final List<Long> gameIds = new ArrayList<>();

    public TestGames(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 종료(FINAL)됐고 정산되지 않은 경기. */
    public long finalUnsettled(LocalDate gameDate, Instant startsAt, long home, long away, int homeScore,
                               int awayScore, Instant finalAt) {
        return game(gameDate, startsAt, home, away, GameStatus.FINAL, homeScore, awayScore, finalAt, null);
    }

    /** 상태·점수·종료·정산 시각을 직접 정한 경기. 점수와 시각은 null 이면 비운다. */
    public long game(LocalDate gameDate, Instant startsAt, long home, long away, GameStatus status,
                     Integer homeScore, Integer awayScore, Instant finalAt, Instant settledAt) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO tb_games (season_year, game_date, starts_at, home_team_id, away_team_id, double_header_no,
                                              status, home_score, away_score, final_at, settled_at, created_at, updated_at)
                        VALUES (:season, :date, :startsAt, :home, :away, 0, :status, :hs, :as, :finalAt, :settledAt,
                                :now, :now)
                        """)
                .param("season", gameDate.getYear())
                .param("date", gameDate)
                .param("startsAt", utc(startsAt))
                .param("home", home)
                .param("away", away)
                .param("status", status.name())
                .param("hs", homeScore)
                .param("as", awayScore)
                .param("finalAt", utc(finalAt))
                .param("settledAt", utc(settledAt))
                .param("now", utc(Instant.now()))
                .update(keys);
        long id = keys.getKey().longValue();
        gameIds.add(id);
        return id;
    }

    /** 출처 이름과 출처 경기 ID 로 저장된 경기 한 행(없으면 null). */
    public Map<String, Object> bySource(String source, String sourceGameId) {
        return jdbc.sql("SELECT * FROM tb_games WHERE source = :s AND source_game_id = :id")
                .param("s", source).param("id", sourceGameId)
                .query().listOfRows().stream().findFirst().orElse(null);
    }

    public void cleanUp() {
        for (Long id : gameIds) {
            deleteGame(id);
        }
        gameIds.clear();
    }

    /** 수집기가 그 출처로 넣은 경기를 모두 지운다. */
    public void cleanUpSource(String source) {
        List<Long> ids = jdbc.sql("SELECT id FROM tb_games WHERE source = :s").param("s", source)
                .query(Long.class).list();
        ids.forEach(this::deleteGame);
    }

    private void deleteGame(Long id) {
        jdbc.sql("DELETE FROM tb_settlements WHERE game_id = :id").param("id", id).update();
        jdbc.sql("DELETE FROM tb_ops_alerts WHERE game_id = :id").param("id", id).update();
        jdbc.sql("DELETE FROM tb_team_prices WHERE game_id = :id").param("id", id).update();
        jdbc.sql("DELETE FROM tb_games WHERE id = :id").param("id", id).update();
    }

    public static LocalDateTime utc(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
