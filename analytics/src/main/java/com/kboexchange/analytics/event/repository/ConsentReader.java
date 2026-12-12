package com.kboexchange.analytics.event.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * 사용 통계 동의를 읽기만 한다(동의 행은 domain user 가 관리한다).
 * 요청마다 DB 의 지금 값을 읽어, 끄면 바로 기록이 멈춘다. 탈퇴한 사용자는 동의 행이 남아 있어도 기록하지 않는다.
 */
@Repository
public class ConsentReader {

    private final JdbcClient jdbc;

    public ConsentReader(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 지금 기록해도 되는지: 동의가 ON 이고 탈퇴하지 않은 사용자. */
    public boolean isTrackingAllowed(long userId) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM tb_analytics_consent c
                        JOIN tb_users u ON u.id = c.user_id
                        WHERE c.user_id = :userId AND c.state = 'ON' AND u.withdrawn_at IS NULL
                        """)
                .param("userId", userId)
                .query(Long.class)
                .single() > 0;
    }
}
