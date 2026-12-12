package com.kboexchange.analytics.event.repository;

import com.kboexchange.analytics.global.common.DbTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** tb_user_identity(기기 ID 와 계정 연결) 접근. */
@Repository
public class UserIdentityRepository {

    private final JdbcClient jdbc;

    public UserIdentityRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 연결을 남긴다. 이미 있으면 처음 연결 시각을 그대로 둔다. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void link(String anonId, long userId, Instant now) {
        jdbc.sql("""
                        INSERT INTO tb_user_identity (anon_id, user_id, linked_at) VALUES (:anonId, :userId, :now)
                        ON DUPLICATE KEY UPDATE linked_at = linked_at
                        """)
                .param("anonId", anonId)
                .param("userId", userId)
                .param("now", DbTime.toDbMillis(now))
                .update();
    }

    /** 그 기기에 처음 연결된 사용자. 로그인 전 기록의 주인이다(동시면 사용자 ID 가 작은 쪽). */
    public Optional<Long> firstUserOf(String anonId) {
        return jdbc.sql("SELECT user_id FROM tb_user_identity WHERE anon_id = :anonId ORDER BY linked_at, user_id LIMIT 1")
                .param("anonId", anonId)
                .query(Long.class)
                .optional();
    }

    public int deleteByUserId(long userId) {
        return jdbc.sql("DELETE FROM tb_user_identity WHERE user_id = :userId").param("userId", userId).update();
    }

    public int deleteLinkedBefore(long userId, Instant changedAt) {
        return jdbc.sql("DELETE FROM tb_user_identity WHERE user_id = :userId AND linked_at < :changedAt")
                .param("userId", userId)
                .param("changedAt", DbTime.toDb(changedAt))
                .update();
    }

    public long countByUserId(long userId) {
        return jdbc.sql("SELECT COUNT(*) FROM tb_user_identity WHERE user_id = :userId")
                .param("userId", userId).query(Long.class).single();
    }

    public List<Long> distinctUserIds() {
        return jdbc.sql("SELECT DISTINCT user_id FROM tb_user_identity").query(Long.class).list();
    }
}
