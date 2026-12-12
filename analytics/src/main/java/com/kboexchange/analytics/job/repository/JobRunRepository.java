package com.kboexchange.analytics.job.repository;

import com.kboexchange.analytics.global.common.DbTime;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * tb_job_runs(배치 잠금과 마지막 실행). 잠금은 한 줄 UPDATE 로 잡아서, 두 서버가 동시에 시도해도 한쪽만 잡는다.
 * 잠금 시간이 지나면(서버가 죽어 풀지 못했으면) 다음 시도가 다시 잡는다.
 */
@Repository
public class JobRunRepository {

    private final JdbcClient jdbc;

    public JobRunRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 잠금을 잡으면 true 와 함께 시작 시각을 남긴다. 다른 쪽이 잡고 있으면 false. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryLock(String jobName, String owner, Instant now, Instant lockedUntil) {
        jdbc.sql("INSERT INTO tb_job_runs (job_name) VALUES (:job) ON DUPLICATE KEY UPDATE job_name = job_name")
                .param("job", jobName)
                .update();
        int updated = jdbc.sql("""
                        UPDATE tb_job_runs SET locked_until = :until, locked_by = :owner, last_started_at = :now
                        WHERE job_name = :job AND (locked_until IS NULL OR locked_until <= :now)
                        """)
                .param("until", DbTime.toDb(lockedUntil))
                .param("owner", owner)
                .param("now", DbTime.toDb(now))
                .param("job", jobName)
                .update();
        return updated == 1;
    }

    /** 잠금을 풀고, 성공했으면 완료 시각을 남긴다. 내가 잡은 잠금만 푼다. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void release(String jobName, String owner, Instant finishedAt) {
        if (finishedAt == null) {
            jdbc.sql("UPDATE tb_job_runs SET locked_until = NULL, locked_by = NULL WHERE job_name = :job AND locked_by = :owner")
                    .param("job", jobName)
                    .param("owner", owner)
                    .update();
            return;
        }
        jdbc.sql("""
                        UPDATE tb_job_runs SET locked_until = NULL, locked_by = NULL, last_finished_at = :finished
                        WHERE job_name = :job AND locked_by = :owner
                        """)
                .param("finished", DbTime.toDb(finishedAt))
                .param("job", jobName)
                .param("owner", owner)
                .update();
    }

    public Optional<Instant> lastFinishedAt(String jobName) {
        return jdbc.sql("SELECT last_finished_at FROM tb_job_runs WHERE job_name = :job")
                .param("job", jobName)
                .query((rs, n) -> Optional.ofNullable(DbTime.fromDb(rs.getObject("last_finished_at", LocalDateTime.class))))
                .optional()
                .flatMap(o -> o);
    }
}
