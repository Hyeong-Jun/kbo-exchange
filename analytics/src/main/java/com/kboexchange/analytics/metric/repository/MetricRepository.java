package com.kboexchange.analytics.metric.repository;

import com.kboexchange.analytics.global.common.DbTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 관리자 지표의 재료를 읽는 네이티브 SQL(docs/api/analytics.md '지표 쿼리'). 계산은 서비스가 한다.
 * 대상 사용자 걸러 내기(내부 계정·미동의·탈퇴 제외)는 {@link #eligibleUsers()} 한 곳에서 한다.
 */
@Repository
public class MetricRepository {

    public record ActiveDay(long userId, LocalDate day) {
    }

    public record Join(long userId, Instant joinedAt) {
    }

    public record FilledOrder(long id, long userId, long leagueMemberId, long teamId, String side, int qty,
                              Instant createdAt) {
    }

    public record FeatureDay(long userId, LocalDate day, String featuresJson) {
    }

    public record OrderSide(long userId, LocalDate day, String side) {
    }

    public record AfterGame(LocalDate gameDate, long userId) {
    }

    private final JdbcClient jdbc;

    public MetricRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 지표 대상: 내부·테스트 계정이 아니고, 지금 사용 통계가 ON 이고, 탈퇴하지 않은 사용자. ID → 가입 시각. */
    public Map<Long, Instant> eligibleUsers() {
        Map<Long, Instant> out = new LinkedHashMap<>();
        jdbc.sql("""
                        SELECT u.id, u.created_at FROM tb_users u
                        JOIN tb_analytics_consent c ON c.user_id = u.id AND c.state = 'ON'
                        WHERE u.is_internal = FALSE AND u.withdrawn_at IS NULL
                        ORDER BY u.id
                        """)
                .query(rs -> {
                    out.put(rs.getLong("id"), DbTime.fromDb(rs.getObject("created_at", LocalDateTime.class)));
                });
        return out;
    }

    /**
     * 활성인 (사용자, 날짜): 일간 요약의 has_user_activity, 주문(거절 포함), 리그 참여. 날짜는 한국 날짜.
     */
    public List<ActiveDay> activeDays(LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT user_id, kst_day AS d FROM tb_user_daily_activity
                        WHERE has_user_activity = TRUE AND kst_day BETWEEN :from AND :to
                        UNION
                        SELECT user_id, DATE(created_at + INTERVAL 9 HOUR) FROM tb_orders
                        WHERE created_at >= :fromUtc AND created_at < :toUtc
                        UNION
                        SELECT user_id, DATE(joined_at + INTERVAL 9 HOUR) FROM tb_league_members
                        WHERE joined_at >= :fromUtc AND joined_at < :toUtc
                        """)
                .param("from", from)
                .param("to", to)
                .param("fromUtc", DbTime.kstDayStart(from))
                .param("toUtc", DbTime.kstDayStart(to.plusDays(1)))
                .query((rs, n) -> new ActiveDay(rs.getLong(1), rs.getObject(2, LocalDate.class)))
                .list();
    }

    /** 일간 요약이 있는 가장 이른 날. 전주 비교 창이 이보다 앞이면 비교하지 않는다. */
    public Optional<LocalDate> dataStart() {
        return jdbc.sql("SELECT MIN(kst_day) FROM tb_user_daily_activity")
                .query((rs, n) -> Optional.ofNullable(rs.getObject(1, LocalDate.class)))
                .optional()
                .flatMap(o -> o);
    }

    public List<Join> joins(Instant from, Instant to) {
        return jdbc.sql("SELECT user_id, joined_at FROM tb_league_members WHERE joined_at >= :from AND joined_at < :to")
                .param("from", DbTime.toDb(from))
                .param("to", DbTime.toDb(to))
                .query((rs, n) -> new Join(rs.getLong("user_id"),
                        DbTime.fromDb(rs.getObject("joined_at", LocalDateTime.class))))
                .list();
    }

    /** 체결된 주문(시각 순). */
    public List<FilledOrder> filledOrders(Instant from, Instant to) {
        return jdbc.sql("""
                        SELECT id, user_id, league_member_id, team_id, side, qty, created_at FROM tb_orders
                        WHERE status = 'FILLED' AND created_at >= :from AND created_at < :to
                        ORDER BY created_at, id
                        """)
                .param("from", DbTime.toDb(from))
                .param("to", DbTime.toDb(to))
                .query((rs, n) -> new FilledOrder(rs.getLong("id"), rs.getLong("user_id"), rs.getLong("league_member_id"),
                        rs.getLong("team_id"), rs.getString("side"), rs.getInt("qty"),
                        DbTime.fromDb(rs.getObject("created_at", LocalDateTime.class))))
                .list();
    }

    /** 경기 정산 시각들(시각 순). */
    public List<Instant> settlementTimes(Instant from, Instant to) {
        return jdbc.sql("SELECT created_at FROM tb_settlements WHERE created_at >= :from AND created_at < :to ORDER BY created_at")
                .param("from", DbTime.toDb(from))
                .param("to", DbTime.toDb(to))
                .query((rs, n) -> DbTime.fromDb(rs.getObject(1, LocalDateTime.class)))
                .list();
    }

    public List<FeatureDay> featureDays(LocalDate from, LocalDate to) {
        return jdbc.sql("SELECT user_id, kst_day, features FROM tb_user_daily_activity WHERE kst_day BETWEEN :from AND :to")
                .param("from", from)
                .param("to", to)
                .query((rs, n) -> new FeatureDay(rs.getLong("user_id"), rs.getObject("kst_day", LocalDate.class),
                        rs.getString("features")))
                .list();
    }

    /** 주문한 (사용자, 날짜, 매수·매도). 거절 주문도 센다(ADM-01 ⑧). */
    public List<OrderSide> orderSides(LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT DISTINCT user_id, DATE(created_at + INTERVAL 9 HOUR) AS d, side FROM tb_orders
                        WHERE created_at >= :fromUtc AND created_at < :toUtc
                        """)
                .param("fromUtc", DbTime.kstDayStart(from))
                .param("toUtc", DbTime.kstDayStart(to.plusDays(1)))
                .query((rs, n) -> new OrderSide(rs.getLong("user_id"), rs.getObject("d", LocalDate.class),
                        rs.getString("side")))
                .list();
    }

    /** 취소되지 않은 경기가 있는 날. */
    public List<LocalDate> gameDays(LocalDate from, LocalDate to) {
        return jdbc.sql("SELECT DISTINCT game_date FROM tb_games WHERE game_date BETWEEN :from AND :to AND status <> 'CANCELED'")
                .param("from", from)
                .param("to", to)
                .query((rs, n) -> rs.getObject(1, LocalDate.class))
                .list();
    }

    /** 경기 종료(final_at) 뒤 2시간 안에 활성 기록(원본 이벤트·주문·리그 참여)이 있는 (경기일, 사용자). */
    public List<AfterGame> afterGameUsers(LocalDate from, LocalDate to) {
        return jdbc.sql("""
                        SELECT DISTINCT g.game_date, x.user_id FROM tb_games g
                        JOIN (
                            SELECT user_id, event_ts AS ts FROM tb_event_raw
                            WHERE late = FALSE AND event_ts >= :fromUtc AND event_ts < :toUtc
                            UNION ALL
                            SELECT user_id, created_at FROM tb_orders WHERE created_at >= :fromUtc AND created_at < :toUtc
                            UNION ALL
                            SELECT user_id, joined_at FROM tb_league_members WHERE joined_at >= :fromUtc AND joined_at < :toUtc
                        ) x ON x.ts >= g.final_at AND x.ts < g.final_at + INTERVAL 2 HOUR
                        WHERE g.game_date BETWEEN :from AND :to AND g.final_at IS NOT NULL AND g.status <> 'CANCELED'
                        """)
                .param("from", from)
                .param("to", to)
                .param("fromUtc", DbTime.kstDayStart(from))
                .param("toUtc", DbTime.kstDayStart(to.plusDays(2)))
                .query((rs, n) -> new AfterGame(rs.getObject(1, LocalDate.class), rs.getLong(2)))
                .list();
    }
}
