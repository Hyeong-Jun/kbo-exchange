package com.kboexchange.analytics.signup.repository;

import com.kboexchange.analytics.signup.domain.SignupFunnelStep;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * tb_signup_funnel_daily 접근. 엔티티 없이 JDBC 로 올린다(INSERT ... ON DUPLICATE KEY UPDATE).
 * 항상 새 트랜잭션(REQUIRES_NEW)이라 업무 트랜잭션과 섞이지 않는다(CLAUDE.md '분석 기록은 업무 트랜잭션 밖에서').
 */
@Repository
public class SignupFunnelDailyRepository {

    /** 이유가 없는 단계의 reason 값. */
    public static final String NO_REASON = "";

    private final JdbcClient jdbc;

    public SignupFunnelDailyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void increment(LocalDate kstDay, SignupFunnelStep step, String reason) {
        jdbc.sql("""
                        INSERT INTO tb_signup_funnel_daily (kst_day, step, reason, cnt)
                        VALUES (:kstDay, :step, :reason, 1)
                        ON DUPLICATE KEY UPDATE cnt = cnt + 1
                        """)
                .param("kstDay", kstDay)
                .param("step", step.name())
                .param("reason", reason == null ? NO_REASON : reason)
                .update();
    }

    @Transactional(readOnly = true)
    public Optional<Integer> count(LocalDate kstDay, SignupFunnelStep step, String reason) {
        return jdbc.sql("SELECT cnt FROM tb_signup_funnel_daily WHERE kst_day = :kstDay AND step = :step AND reason = :reason")
                .param("kstDay", kstDay)
                .param("step", step.name())
                .param("reason", reason)
                .query(Integer.class)
                .optional();
    }

    public Optional<Integer> count(LocalDate kstDay, SignupFunnelStep step) {
        return count(kstDay, step, NO_REASON);
    }

    /** 기간(양 끝 포함)의 (단계, 이유)별 합계. 키는 "STEP" 또는 "STEP:reason". */
    @Transactional(readOnly = true)
    public Map<String, Long> sumBetween(LocalDate from, LocalDate to) {
        Map<String, Long> out = new HashMap<>();
        jdbc.sql("""
                        SELECT step, reason, SUM(cnt) AS total FROM tb_signup_funnel_daily
                        WHERE kst_day BETWEEN :from AND :to GROUP BY step, reason
                        """)
                .param("from", from)
                .param("to", to)
                .query(rs -> {
                    String reason = rs.getString("reason");
                    String key = reason == null || reason.isEmpty()
                            ? rs.getString("step") : rs.getString("step") + ":" + reason;
                    out.merge(key, rs.getLong("total"), Long::sum);
                });
        return out;
    }

    /** 보관 기간(1년)이 지난 개수를 지운다. */
    public int deleteBefore(LocalDate kstDay) {
        return jdbc.sql("DELETE FROM tb_signup_funnel_daily WHERE kst_day < :kstDay").param("kstDay", kstDay).update();
    }
}
