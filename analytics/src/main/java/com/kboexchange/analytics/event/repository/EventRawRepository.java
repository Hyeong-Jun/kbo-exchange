package com.kboexchange.analytics.event.repository;

import com.kboexchange.analytics.event.dto.RawEvent;
import com.kboexchange.analytics.global.common.DbTime;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.List;

/**
 * tb_event_raw 접근. 엔티티 없이 JDBC 로 쓴다.
 * 저장은 항상 새 트랜잭션이라 업무 트랜잭션과 섞이지 않는다(CLAUDE.md '분석 기록은 업무 트랜잭션 밖에서').
 */
@Repository
public class EventRawRepository {

    /** 같은 event_id 는 한 번만 저장한다. INSERT IGNORE 는 값 잘림 같은 다른 오류까지 삼켜서 쓰지 않는다. */
    private static final String INSERT_SQL = """
            INSERT INTO tb_event_raw (event_id, name, source, user_id, anon_id, screen, props, client_ts, event_ts,
                                      received_at, late, app_version, platform)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE event_id = event_id
            """;

    private final JdbcTemplate jdbcTemplate;
    private final JdbcClient jdbc;

    public EventRawRepository(JdbcTemplate jdbcTemplate, JdbcClient jdbc) {
        this.jdbcTemplate = jdbcTemplate;
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void insertAll(List<RawEvent> events) {
        if (events.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(INSERT_SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                RawEvent e = events.get(i);
                ps.setString(1, e.eventId());
                ps.setString(2, e.name());
                ps.setString(3, e.source().code());
                ps.setLong(4, e.userId());
                ps.setString(5, e.anonId());
                ps.setString(6, e.screen());
                if (e.propsJson() == null) {
                    ps.setNull(7, Types.VARCHAR);
                } else {
                    ps.setString(7, e.propsJson());
                }
                ps.setObject(8, DbTime.toDbMillis(e.clientTs()));
                ps.setObject(9, DbTime.toDbMillis(e.eventTs()));
                ps.setObject(10, DbTime.toDbMillis(e.receivedAt()));
                ps.setBoolean(11, e.late());
                ps.setString(12, e.appVersion());
                ps.setString(13, e.platform());
            }

            @Override
            public int getBatchSize() {
                return events.size();
            }
        });
    }

    /** 그 사용자의 원본을 chunk 개씩 나눠 지운다. 지운 수. */
    public int deleteByUserId(long userId, int chunk) {
        int total = 0;
        int deleted;
        do {
            deleted = jdbc.sql("DELETE FROM tb_event_raw WHERE user_id = :userId LIMIT " + chunk)
                    .param("userId", userId)
                    .update();
            total += deleted;
        } while (deleted == chunk);
        return total;
    }

    /** 동의를 다시 켠 사용자의, 다시 켜기 전에 받은 원본을 지운다(철회 기간 앞의 기록). */
    public int deleteReceivedBefore(long userId, Instant changedAt, int chunk) {
        int total = 0;
        int deleted;
        do {
            deleted = jdbc.sql("DELETE FROM tb_event_raw WHERE user_id = :userId AND received_at < :changedAt LIMIT " + chunk)
                    .param("userId", userId)
                    .param("changedAt", DbTime.toDb(changedAt))
                    .update();
            total += deleted;
        } while (deleted == chunk);
        return total;
    }

    /** 보관 기간(received_at 기준)이 지난 원본을 chunk 개씩 지운다. */
    public int deleteReceivedBefore(Instant cutoff, int chunk) {
        int total = 0;
        int deleted;
        do {
            deleted = jdbc.sql("DELETE FROM tb_event_raw WHERE received_at < :cutoff ORDER BY received_at LIMIT " + chunk)
                    .param("cutoff", DbTime.toDb(cutoff))
                    .update();
            total += deleted;
        } while (deleted == chunk);
        return total;
    }

    public long countByUserId(long userId) {
        return jdbc.sql("SELECT COUNT(*) FROM tb_event_raw WHERE user_id = :userId")
                .param("userId", userId)
                .query(Long.class)
                .single();
    }

    /** 원본이 있는 사용자 ID 들. 계정 행이 없는 고아를 찾는 데 쓴다. */
    public List<Long> distinctUserIds() {
        return jdbc.sql("SELECT DISTINCT user_id FROM tb_event_raw").query(Long.class).list();
    }
}
