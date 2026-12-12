package com.kboexchange.domain.market;

import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.GameType;
import com.kboexchange.domain.market.domain.PostseasonRound;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * 테스트용 경기·기준가 행을 tb_games, tb_team_prices 에 직접 넣는다(경기 데이터 출처가 아직 없어 4단계는 이렇게 만든다).
 * 넣은 행은 기억해 두고 {@link #cleanUp()} 으로 지운다. 날짜는 모두 지어낸 값이다.
 * 정산이 만든 행(정산 기록·멤버 정산 내역·가격 행)과 지연 알림도 경기 ID 로 함께 지운다.
 */
public class GameFixture {

    private final JdbcClient jdbc;
    private final List<Long> gameIds = new ArrayList<>();
    private final List<Long> priceIds = new ArrayList<>();

    public GameFixture(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 정규시즌 경기 한 행. 점수·종료·정산 시각은 null 허용. */
    public long game(LocalDate gameDate, Instant startsAt, long homeTeamId, long awayTeamId, int doubleHeaderNo,
                     GameStatus status, Integer homeScore, Integer awayScore, Instant finalAt, Instant settledAt) {
        return insert(gameDate, startsAt, homeTeamId, awayTeamId, doubleHeaderNo, GameType.REGULAR, null, status,
                homeScore, awayScore, finalAt, settledAt);
    }

    /** 포스트시즌 경기 한 행. */
    public long postseasonGame(LocalDate gameDate, Instant startsAt, long homeTeamId, long awayTeamId,
                               PostseasonRound round, GameStatus status, Integer homeScore, Integer awayScore,
                               Instant finalAt, Instant settledAt) {
        return insert(gameDate, startsAt, homeTeamId, awayTeamId, 0, GameType.POSTSEASON, round, status, homeScore,
                awayScore, finalAt, settledAt);
    }

    /** 다른 곳(서비스)이 만든 경기도 정리 대상에 넣는다. */
    public void track(long gameId) {
        gameIds.add(gameId);
    }

    private long insert(LocalDate gameDate, Instant startsAt, long homeTeamId, long awayTeamId, int doubleHeaderNo,
                        GameType gameType, PostseasonRound round, GameStatus status, Integer homeScore,
                        Integer awayScore, Instant finalAt, Instant settledAt) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO tb_games (season_year, game_date, starts_at, home_team_id, away_team_id, double_header_no,
                                              game_type, postseason_round,
                                              status, home_score, away_score, final_at, settled_at, created_at, updated_at)
                        VALUES (:season, :date, :startsAt, :home, :away, :dh, :type, :round,
                                :status, :hs, :as, :finalAt, :settledAt, :now, :now)
                        """)
                .param("season", gameDate.getYear())
                .param("date", gameDate)
                .param("startsAt", utc(startsAt))
                .param("home", homeTeamId)
                .param("away", awayTeamId)
                .param("dh", doubleHeaderNo)
                .param("type", gameType.name())
                .param("round", round == null ? null : round.name())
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

    /** 오늘(한국 날짜) 치르는 경기. 시작 시각만 다르게. */
    public long todayGame(Instant now, Instant startsAt, long homeTeamId, long awayTeamId, GameStatus status) {
        return game(KoreaTime.dateOf(now), startsAt, homeTeamId, awayTeamId, 0, status, null, null, null, null);
    }

    /** 기준가 행(정산 결과). gameId 가 null 이면 개막가 모양. */
    public long price(long teamId, LocalDate priceDate, Long gameId, long price, BigDecimal changePct) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO tb_team_prices (team_id, season_year, price_date, game_id, price, change_pct, created_at)
                        VALUES (:team, :season, :date, :game, :price, :pct, :now)
                        """)
                .param("team", teamId)
                .param("season", priceDate.getYear())
                .param("date", priceDate)
                .param("game", gameId)
                .param("price", price)
                .param("pct", changePct)
                .param("now", utc(Instant.now()))
                .update(keys);
        long id = keys.getKey().longValue();
        priceIds.add(id);
        return id;
    }

    /** 경기에 딸린 정산 기록(멤버 내역은 CASCADE)·알림·가격 행을 먼저(FK), 그다음 경기를 지운다. */
    public void cleanUp() {
        for (Long id : gameIds) {
            jdbc.sql("DELETE FROM tb_settlements WHERE game_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_ops_alerts WHERE game_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_team_prices WHERE game_id = :id").param("id", id).update();
        }
        for (Long id : priceIds) {
            jdbc.sql("DELETE FROM tb_team_prices WHERE id = :id").param("id", id).update();
        }
        for (Long id : gameIds) {
            jdbc.sql("DELETE FROM tb_games WHERE id = :id").param("id", id).update();
        }
        priceIds.clear();
        gameIds.clear();
    }

    /** 세션 시간대가 UTC 라 LocalDateTime(UTC) 로 넘긴다. */
    private static LocalDateTime utc(Instant instant) {
        return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
