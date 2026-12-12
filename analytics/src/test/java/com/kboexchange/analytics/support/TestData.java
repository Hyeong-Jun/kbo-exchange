package com.kboexchange.analytics.support;

import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.event.domain.UuidV7;
import com.kboexchange.analytics.event.dto.RawEvent;
import com.kboexchange.analytics.event.repository.EventRawRepository;
import com.kboexchange.analytics.global.common.DbTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 테스트 데이터를 시각까지 정해서 넣는다(업무 서비스를 거치면 '지금' 시각만 쓸 수 있어서). 사람 이름은 넣지 않는다.
 * 지표 테스트는 전체 숫자를 보므로 {@link #resetAll()}로 업무·분석 테이블을 비우고 시작한다(구단·가격 규칙 seed 는 남긴다).
 */
@Component
public class TestData {

    private static final ZoneOffset KST = ZoneOffset.ofHours(9);

    private final JdbcClient jdbc;
    private final EventRawRepository eventRawRepository;

    public TestData(JdbcClient jdbc, EventRawRepository eventRawRepository) {
        this.jdbc = jdbc;
        this.eventRawRepository = eventRawRepository;
    }

    /** 한국 시각 → Instant. */
    public static Instant kst(LocalDate day, int hour, int minute) {
        return day.atTime(LocalTime.of(hour, minute)).toInstant(KST);
    }

    public void resetAll() {
        for (String sql : List.of(
                "DELETE FROM tb_member_settlements",
                "DELETE FROM tb_settlements",
                "DELETE FROM tb_rank_snapshots",
                "DELETE FROM tb_orders",
                "DELETE FROM tb_holdings",
                "UPDATE tb_users SET last_league_id = NULL, invited_by = NULL",
                "DELETE FROM tb_league_members",
                "DELETE FROM tb_league_invites",
                "DELETE FROM tb_leagues",
                "DELETE FROM tb_team_prices WHERE game_id IS NOT NULL OR season_year >= 2030",
                "DELETE FROM tb_ops_alerts",
                "DELETE FROM tb_games",
                "DELETE FROM tb_analytics_consent",
                "DELETE FROM tb_user_agreements",
                "DELETE FROM tb_login_logs",
                "DELETE FROM tb_admin_audit_logs",
                "DELETE FROM tb_users",
                "DELETE FROM tb_event_raw",
                "DELETE FROM tb_user_identity",
                "DELETE FROM tb_user_daily_activity",
                "DELETE FROM tb_user_team_daily",
                "DELETE FROM tb_analytics_ingest_daily",
                "DELETE FROM tb_signup_funnel_daily",
                "UPDATE tb_job_runs SET locked_until = NULL, locked_by = NULL, last_started_at = NULL, last_finished_at = NULL")) {
            jdbc.sql(sql).update();
        }
    }

    /** 사용자. consent 가 null 이면 동의 행을 만들지 않는다. 동의 시각은 가입 시각. */
    public long user(Instant createdAt, String consent) {
        return user(createdAt, consent, createdAt, false);
    }

    public long user(Instant createdAt, String consent, Instant consentChangedAt, boolean internal) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO tb_users (kakao_id, is_internal, created_at) VALUES (:kakao, :internal, :createdAt)")
                .param("kakao", "test-" + UUID.randomUUID())
                .param("internal", internal)
                .param("createdAt", DbTime.toDb(createdAt))
                .update(key);
        long id = Objects.requireNonNull(key.getKey()).longValue();
        if (consent != null) {
            jdbc.sql("INSERT INTO tb_analytics_consent (user_id, state, changed_at) VALUES (:id, :state, :at)")
                    .param("id", id).param("state", consent).param("at", DbTime.toDb(consentChangedAt))
                    .update();
        }
        return id;
    }

    public void setConsent(long userId, String state, Instant changedAt) {
        jdbc.sql("UPDATE tb_analytics_consent SET state = :state, changed_at = :at WHERE user_id = :id")
                .param("state", state).param("at", DbTime.toDb(changedAt)).param("id", userId).update();
    }

    public void withdraw(long userId, Instant at) {
        jdbc.sql("UPDATE tb_users SET withdrawn_at = :at WHERE id = :id")
                .param("at", DbTime.toDb(at)).param("id", userId).update();
    }

    public long league(long ownerUserId, Instant createdAt) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO tb_leagues (name, owner_user_id, max_members, created_at) VALUES ('테스트 리그', :owner, 20, :at)")
                .param("owner", ownerUserId).param("at", DbTime.toDb(createdAt)).update(key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    public long member(long leagueId, long userId, String role, Instant joinedAt) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO tb_league_members (league_id, user_id, role, initial_cash, cash, joined_at)
                        VALUES (:league, :user, :role, 1000000, 1000000, :at)
                        """)
                .param("league", leagueId).param("user", userId).param("role", role).param("at", DbTime.toDb(joinedAt))
                .update(key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    /** 주문. status 는 FILLED 또는 REJECTED. */
    public long order(long leagueId, long userId, long memberId, long teamId, String side, int qty, long price,
                      String status, Instant at) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO tb_orders (client_order_id, league_id, user_id, league_member_id, team_id, side, qty, price,
                                               amount, status, reject_reason, created_at)
                        VALUES (:cid, :league, :user, :member, :team, :side, :qty, :price, :amount, :status, :reason, :at)
                        """)
                .param("cid", UUID.randomUUID().toString())
                .param("league", leagueId).param("user", userId).param("member", memberId).param("team", teamId)
                .param("side", side).param("qty", qty).param("price", price).param("amount", (long) qty * price)
                .param("status", status).param("reason", "REJECTED".equals(status) ? "TRADING_CLOSED" : null)
                .param("at", DbTime.toDb(at))
                .update(key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    /** 경기(홈 1, 원정 2). finalAt 이 있으면 FINAL. */
    public long game(LocalDate gameDate, Instant startsAt, Instant finalAt, String status) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO tb_games (season_year, game_date, starts_at, home_team_id, away_team_id, status, final_at,
                                              created_at, updated_at)
                        VALUES (:year, :date, :starts, 1, 2, :status, :final, :starts, :starts)
                        """)
                .param("year", gameDate.getYear()).param("date", gameDate).param("starts", DbTime.toDb(startsAt))
                .param("status", status).param("final", DbTime.toDb(finalAt))
                .update(key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    /** 경기 정산 한 건(가격 변화·배당 0). */
    public long settlement(long gameId, LocalDate kstDate, Instant createdAt) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO tb_settlements (game_id, kst_date, price_rule_id, winner_team_id, home_change_pct, away_change_pct,
                                                    home_price_before, home_price_after, away_price_before, away_price_after,
                                                    dividend_per_share, source, created_at)
                        VALUES (:game, :date, (SELECT MIN(id) FROM tb_price_rules), NULL, 0, 0, 10000, 10000, 10000, 10000, 0,
                                'ADMIN', :at)
                        """)
                .param("game", gameId).param("date", kstDate).param("at", DbTime.toDb(createdAt))
                .update(key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }

    /** 멤버 정산 내역(배당). */
    public void memberDividend(long settlementId, long leagueId, long memberId, long userId, long teamId, int qty,
                               long dividend, Instant at) {
        jdbc.sql("""
                        INSERT INTO tb_member_settlements (settlement_id, league_id, league_member_id, user_id, team_id, qty,
                                                           price_before, price_after, price_change_amount, dividend_per_share,
                                                           dividend_amount, created_at)
                        VALUES (:s, :league, :member, :user, :team, :qty, 10000, 10000, 0, :per, :amount, :at)
                        """)
                .param("s", settlementId).param("league", leagueId).param("member", memberId).param("user", userId)
                .param("team", teamId).param("qty", qty).param("per", qty == 0 ? 0 : dividend / qty)
                .param("amount", dividend).param("at", DbTime.toDb(at))
                .update();
    }

    public void snapshot(long leagueId, long userId, long memberId, LocalDate date, String returnPct, int rank) {
        jdbc.sql("""
                        INSERT INTO tb_rank_snapshots (league_id, user_id, league_member_id, kst_date, total_assets, return_pct,
                                                       rank_no, created_at)
                        VALUES (:league, :user, :member, :date, 1000000, :pct, :rank, UTC_TIMESTAMP(6))
                        """)
                .param("league", leagueId).param("user", userId).param("member", memberId).param("date", date)
                .param("pct", new java.math.BigDecimal(returnPct)).param("rank", rank)
                .update();
    }

    /** 그 시즌의 새 기준가 행(가장 최근 행이 지금 기준가). */
    public void price(long teamId, int season, LocalDate date, long price) {
        jdbc.sql("""
                        INSERT INTO tb_team_prices (team_id, season_year, price_date, game_id, price, change_pct, created_at)
                        VALUES (:team, :season, :date, NULL, :price, 0, UTC_TIMESTAMP(6))
                        """)
                .param("team", teamId).param("season", season).param("date", date).param("price", price)
                .update();
    }

    /** 원본 이벤트 한 행을 시각을 정해 넣는다(received = event 시각). */
    public void event(long userId, EventSource source, String name, String propsJson, Instant eventTs) {
        event(userId, source, name, propsJson, eventTs, eventTs, false);
    }

    public void event(long userId, EventSource source, String name, String propsJson, Instant eventTs,
                      Instant receivedAt, boolean late) {
        eventRawRepository.insertAll(List.of(new RawEvent(UuidV7.next(eventTs), name, source, userId,
                source == EventSource.CLIENT ? UUID.randomUUID().toString() : null, null, propsJson,
                source == EventSource.CLIENT ? eventTs : null, eventTs, receivedAt, late, null, null)));
    }

    public long count(String sql, Object... userIdParam) {
        JdbcClient.StatementSpec spec = jdbc.sql(sql);
        for (int i = 0; i < userIdParam.length; i++) {
            spec = spec.param(i + 1, userIdParam[i]);
        }
        return spec.query(Long.class).single();
    }

    /** 그 사용자 행 수를 분석 테이블 네 곳에서 센다. */
    public long analyticsRows(long userId) {
        return count("""
                SELECT (SELECT COUNT(*) FROM tb_event_raw WHERE user_id = ?)
                     + (SELECT COUNT(*) FROM tb_user_identity WHERE user_id = ?)
                     + (SELECT COUNT(*) FROM tb_user_daily_activity WHERE user_id = ?)
                     + (SELECT COUNT(*) FROM tb_user_team_daily WHERE user_id = ?)
                """, userId, userId, userId, userId);
    }

    public void identity(String anonId, long userId, Instant linkedAt) {
        jdbc.sql("INSERT INTO tb_user_identity (anon_id, user_id, linked_at) VALUES (:a, :u, :t)")
                .param("a", anonId).param("u", userId).param("t", DbTime.toDbMillis(linkedAt)).update();
    }

    public void daily(long userId, LocalDate day, boolean server, boolean user) {
        daily(userId, day, "{}", server, user);
    }

    public void daily(long userId, LocalDate day, String featuresJson, boolean server, boolean user) {
        jdbc.sql("""
                        INSERT INTO tb_user_daily_activity (user_id, kst_day, events, features, has_server_activity, has_user_activity)
                        VALUES (:u, :d, 1, :f, :s, :a)
                        """)
                .param("u", userId).param("d", day).param("f", featuresJson).param("s", server).param("a", user)
                .update();
    }

    /** 일간 요약이 그 시각에 끝난 것으로 둔다(asOf·수집 경고 기준). */
    public void summaryFinishedAt(Instant finishedAt) {
        jdbc.sql("UPDATE tb_job_runs SET last_finished_at = :t WHERE job_name = 'DAILY_ACTIVITY_SUMMARY'")
                .param("t", DbTime.toDb(finishedAt)).update();
    }

    public void teamDaily(long userId, LocalDate day, String teamCode, int views, Instant lastViewedAt) {
        jdbc.sql("""
                        INSERT INTO tb_user_team_daily (user_id, kst_day, team_code, views, last_viewed_at)
                        VALUES (:u, :d, :c, :v, :t)
                        """)
                .param("u", userId).param("d", day).param("c", teamCode).param("v", views)
                .param("t", DbTime.toDbMillis(lastViewedAt)).update();
    }
}
