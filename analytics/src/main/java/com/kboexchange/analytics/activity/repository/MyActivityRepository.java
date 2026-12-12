package com.kboexchange.analytics.activity.repository;

import com.kboexchange.analytics.global.common.DbTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 내 활동(USR-02)의 재료를 읽는 네이티브 SQL. 그 리그·그 사용자·그 시즌(1월 1일~12월 31일 KST)만 읽는다. */
@Repository
public class MyActivityRepository {

    public record Snapshot(LocalDate date, BigDecimal returnPct, int rank) {
    }

    public record Fill(long teamId, String side, int qty, long price) {
    }

    public record Team(long id, String code, String shortName) {
    }

    public record TeamViewSum(String teamCode, long views, Instant lastViewedAt) {
    }

    private final JdbcClient jdbc;

    public MyActivityRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Snapshot> snapshots(long leagueId, long userId, LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT kst_date, return_pct, rank_no FROM tb_rank_snapshots
                        WHERE league_id = :leagueId AND user_id = :userId AND kst_date BETWEEN :from AND :to
                        ORDER BY kst_date
                        """)
                .param("leagueId", leagueId).param("userId", userId).param("from", from).param("to", to)
                .query((rs, n) -> new Snapshot(rs.getObject("kst_date", LocalDate.class), rs.getBigDecimal("return_pct"),
                        rs.getInt("rank_no")))
                .list();
    }

    /** 체결 주문(시각 순). */
    public List<Fill> fills(long leagueId, long userId, Instant from, Instant to) {
        return jdbc.sql("""
                        SELECT team_id, side, qty, price FROM tb_orders
                        WHERE league_id = :leagueId AND user_id = :userId AND status = 'FILLED'
                          AND created_at >= :from AND created_at < :to
                        ORDER BY created_at, id
                        """)
                .param("leagueId", leagueId).param("userId", userId)
                .param("from", DbTime.toDb(from)).param("to", DbTime.toDb(to))
                .query((rs, n) -> new Fill(rs.getLong("team_id"), rs.getString("side"), rs.getInt("qty"), rs.getLong("price")))
                .list();
    }

    /** 구단별 받은 배당 합계. */
    public Map<Long, Long> dividendsByTeam(long leagueId, long userId, Instant from, Instant to) {
        Map<Long, Long> out = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT team_id, SUM(dividend_amount) AS total FROM tb_member_settlements
                        WHERE league_id = :leagueId AND user_id = :userId AND created_at >= :from AND created_at < :to
                        GROUP BY team_id ORDER BY team_id
                        """)
                .param("leagueId", leagueId).param("userId", userId)
                .param("from", DbTime.toDb(from)).param("to", DbTime.toDb(to))
                .query(rs -> {
                    out.put(rs.getLong("team_id"), rs.getLong("total"));
                });
        return out;
    }

    /** 그 시즌의 구단별 마지막 기준가. 올해면 지금 기준가다. */
    public Map<Long, Long> lastPrices(int season) {
        Map<Long, Long> out = new HashMap<>();
        jdbc.sql("""
                        SELECT p.team_id, p.price FROM tb_team_prices p
                        JOIN (SELECT team_id, MAX(id) AS id FROM tb_team_prices WHERE season_year = :season GROUP BY team_id) m
                          ON m.id = p.id
                        """)
                .param("season", season)
                .query(rs -> {
                    out.put(rs.getLong("team_id"), rs.getLong("price"));
                });
        return out;
    }

    public Map<Long, Team> teams() {
        Map<Long, Team> out = new LinkedHashMap<>();
        jdbc.sql("SELECT id, code, short_name FROM tb_teams ORDER BY id")
                .query(rs -> {
                    out.put(rs.getLong("id"), new Team(rs.getLong("id"), rs.getString("code"), rs.getString("short_name")));
                });
        return out;
    }

    /** 서버 기록(조회 API·주문·리그 참여)이 있었던 날. */
    public List<LocalDate> serverActivityDays(long userId, LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT kst_day FROM tb_user_daily_activity
                        WHERE user_id = :userId AND has_server_activity = TRUE AND kst_day BETWEEN :from AND :to
                        ORDER BY kst_day
                        """)
                .param("userId", userId).param("from", from).param("to", to)
                .query((rs, n) -> rs.getObject(1, LocalDate.class))
                .list();
    }

    public List<TeamViewSum> teamViews(long userId, LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT team_code, SUM(views) AS views, MAX(last_viewed_at) AS last_viewed_at FROM tb_user_team_daily
                        WHERE user_id = :userId AND kst_day BETWEEN :from AND :to
                        GROUP BY team_code
                        """)
                .param("userId", userId).param("from", from).param("to", to)
                .query((rs, n) -> new TeamViewSum(rs.getString("team_code"), rs.getLong("views"),
                        DbTime.fromDb(rs.getObject("last_viewed_at", LocalDateTime.class))))
                .list();
    }
}
