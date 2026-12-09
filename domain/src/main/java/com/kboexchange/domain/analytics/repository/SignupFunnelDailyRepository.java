package com.kboexchange.domain.analytics.repository;

import com.kboexchange.domain.analytics.domain.SignupFunnelStep;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Optional;

/**
 * tb_signup_funnel_daily 접근. 엔티티 없이 JDBC로 올린다(INSERT ... ON DUPLICATE KEY UPDATE).
 * 항상 새 트랜잭션(REQUIRES_NEW)이라 업무 트랜잭션과 섞이지 않는다(CLAUDE.md '분석 기록은 업무 트랜잭션 밖에서').
 */
@Repository
public class SignupFunnelDailyRepository {

    private final JdbcClient jdbc;

    public SignupFunnelDailyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void increment(LocalDate kstDay, SignupFunnelStep step) {
        jdbc.sql("""
                INSERT INTO tb_signup_funnel_daily (kst_day, step, reason, cnt)
                VALUES (:kstDay, :step, '', 1)
                ON DUPLICATE KEY UPDATE cnt = cnt + 1
                """)
                .param("kstDay", kstDay)
                .param("step", step.name())
                .update();
    }

    @Transactional(readOnly = true)
    public Optional<Integer> count(LocalDate kstDay, SignupFunnelStep step) {
        return jdbc.sql("SELECT cnt FROM tb_signup_funnel_daily WHERE kst_day = :kstDay AND step = :step AND reason = ''")
                .param("kstDay", kstDay)
                .param("step", step.name())
                .query(Integer.class)
                .optional();
    }
}
