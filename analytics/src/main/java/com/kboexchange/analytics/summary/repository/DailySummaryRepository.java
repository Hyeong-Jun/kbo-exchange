package com.kboexchange.analytics.summary.repository;

import com.kboexchange.analytics.global.common.DbTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 일간 요약(tb_user_daily_activity, tb_user_team_daily) 만들기·지우기. 네이티브 SQL.
 * 대상은 그날 동의가 ON 이었던 사용자다: 지금 ON 이고, 다시 켠 날(changed_at 의 한국 날짜) 이후이며,
 * 다시 켠 뒤에 생긴 기록(받은 시각·주문 시각·참여 시각 ≥ changed_at)만 센다. 탈퇴한 사용자는 뺀다.
 */
@Repository
public class DailySummaryRepository {

    /** 그날 대상 사용자의 기록을 이름·출처·화면별로 센 한 줄. */
    public record EventCount(long userId, String source, String name, String screen, long count) {
    }

    /** 그날 대상 사용자의 주문·리그 참여 수. */
    public record BusinessCount(long userId, long orders, long joins) {
    }

    /** 그날 구단별 조회 수. */
    public record TeamViews(long userId, String teamCode, long views, Instant lastViewedAt) {
    }

    /** 만들 행. featuresJson 은 기능 이름 → 횟수. */
    public record DailyRow(long userId, LocalDate kstDay, int events, String featuresJson, boolean hasServerActivity,
                           boolean hasUserActivity) {
    }

    private static final String CONSENT_ON = """
            JOIN tb_analytics_consent c ON c.user_id = %1$s.user_id AND c.state = 'ON'
            JOIN tb_users u ON u.id = %1$s.user_id AND u.withdrawn_at IS NULL
            """;

    private final JdbcClient jdbc;

    public DailySummaryRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void deleteDay(LocalDate kstDay) {
        jdbc.sql("DELETE FROM tb_user_daily_activity WHERE kst_day = :day").param("day", kstDay).update();
        jdbc.sql("DELETE FROM tb_user_team_daily WHERE kst_day = :day").param("day", kstDay).update();
    }

    public List<EventCount> eventCounts(LocalDate kstDay) {
        return jdbc.sql("""
                        SELECT e.user_id, e.source, e.name,
                               JSON_VALUE(e.props, '$.screen') AS screen, COUNT(*) AS cnt
                        FROM tb_event_raw e
                        %s
                        WHERE e.kst_day = :day AND e.late = FALSE
                          AND e.received_at >= c.changed_at
                          AND DATE(c.changed_at + INTERVAL 9 HOUR) <= :day
                        GROUP BY e.user_id, e.source, e.name, screen
                        """.formatted(CONSENT_ON.formatted("e")))
                .param("day", kstDay)
                .query((rs, n) -> new EventCount(rs.getLong("user_id"), rs.getString("source"), rs.getString("name"),
                        rs.getString("screen"), rs.getLong("cnt")))
                .list();
    }

    public List<BusinessCount> businessCounts(LocalDate kstDay) {
        LocalDateTime from = DbTime.kstDayStart(kstDay);
        LocalDateTime to = DbTime.kstDayStart(kstDay.plusDays(1));
        List<BusinessCount> out = new ArrayList<>();
        jdbc.sql("""
                        SELECT x.user_id, SUM(x.orders) AS orders, SUM(x.joins) AS joins FROM (
                            SELECT o.user_id, COUNT(*) AS orders, 0 AS joins
                            FROM tb_orders o
                            %s
                            WHERE o.created_at >= :from AND o.created_at < :to AND o.created_at >= c.changed_at
                            GROUP BY o.user_id
                            UNION ALL
                            SELECT m.user_id, 0 AS orders, COUNT(*) AS joins
                            FROM tb_league_members m
                            %s
                            WHERE m.joined_at >= :from AND m.joined_at < :to AND m.joined_at >= c.changed_at
                            GROUP BY m.user_id
                        ) x GROUP BY x.user_id
                        """.formatted(CONSENT_ON.formatted("o"), CONSENT_ON.formatted("m")))
                .param("from", from)
                .param("to", to)
                .query(rs -> {
                    out.add(new BusinessCount(rs.getLong("user_id"), rs.getLong("orders"), rs.getLong("joins")));
                });
        return out;
    }

    public List<TeamViews> teamViews(LocalDate kstDay) {
        return jdbc.sql("""
                        SELECT e.user_id, JSON_VALUE(e.props, '$.team_code') AS team_code,
                               COUNT(*) AS views, MAX(e.event_ts) AS last_viewed_at
                        FROM tb_event_raw e
                        %s
                        WHERE e.kst_day = :day AND e.late = FALSE AND e.name = 'team_view' AND e.source = 'server'
                          AND e.received_at >= c.changed_at
                          AND DATE(c.changed_at + INTERVAL 9 HOUR) <= :day
                        GROUP BY e.user_id, team_code
                        HAVING team_code IS NOT NULL
                        """.formatted(CONSENT_ON.formatted("e")))
                .param("day", kstDay)
                .query((rs, n) -> new TeamViews(rs.getLong("user_id"), rs.getString("team_code"), rs.getLong("views"),
                        DbTime.fromDb(rs.getObject("last_viewed_at", LocalDateTime.class))))
                .list();
    }

    public void insertDaily(DailyRow row) {
        jdbc.sql("""
                        INSERT INTO tb_user_daily_activity (user_id, kst_day, events, features, has_server_activity, has_user_activity)
                        VALUES (:userId, :day, :events, :features, :server, :user)
                        """)
                .param("userId", row.userId())
                .param("day", row.kstDay())
                .param("events", row.events())
                .param("features", row.featuresJson())
                .param("server", row.hasServerActivity())
                .param("user", row.hasUserActivity())
                .update();
    }

    public void insertTeam(LocalDate kstDay, TeamViews views) {
        jdbc.sql("""
                        INSERT INTO tb_user_team_daily (user_id, kst_day, team_code, views, last_viewed_at)
                        VALUES (:userId, :day, :team, :views, :last)
                        """)
                .param("userId", views.userId())
                .param("day", kstDay)
                .param("team", views.teamCode())
                .param("views", views.views())
                .param("last", DbTime.toDbMillis(views.lastViewedAt()))
                .update();
    }

    // ---- 삭제(탈퇴·철회) ----

    public int deleteByUserId(long userId) {
        int a = jdbc.sql("DELETE FROM tb_user_daily_activity WHERE user_id = :userId").param("userId", userId).update();
        int b = jdbc.sql("DELETE FROM tb_user_team_daily WHERE user_id = :userId").param("userId", userId).update();
        return a + b;
    }

    /** 다시 켠 날보다 앞의 요약을 지운다. 다시 켠 날 자체는 일간 요약 작업이 다시 만든다. */
    public int deleteBeforeDay(long userId, LocalDate kstDay) {
        int a = jdbc.sql("DELETE FROM tb_user_daily_activity WHERE user_id = :userId AND kst_day < :day")
                .param("userId", userId).param("day", kstDay).update();
        int b = jdbc.sql("DELETE FROM tb_user_team_daily WHERE user_id = :userId AND kst_day < :day")
                .param("userId", userId).param("day", kstDay).update();
        return a + b;
    }

    public long countByUserId(long userId) {
        return jdbc.sql("""
                        SELECT (SELECT COUNT(*) FROM tb_user_daily_activity WHERE user_id = :userId)
                             + (SELECT COUNT(*) FROM tb_user_team_daily WHERE user_id = :userId)
                        """)
                .param("userId", userId).query(Long.class).single();
    }

    public List<Long> distinctUserIds() {
        return jdbc.sql("""
                        SELECT user_id FROM tb_user_daily_activity
                        UNION SELECT user_id FROM tb_user_team_daily
                        """).query(Long.class).list();
    }
}
