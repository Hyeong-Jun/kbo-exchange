package com.kboexchange.analytics.job.service;

import com.kboexchange.analytics.job.repository.JobRunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.lang.management.ManagementFactory;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/**
 * 분석 배치를 tb_job_runs 잠금 안에서 돌린다. 여러 서버·두 번 실행이 겹쳐도 한 번만 돈다.
 * 끝나면 완료 시각을 남긴다. 실패하면 잠금만 풀고 완료 시각은 그대로 둔다.
 */
@Service
public class JobRunner {

    private static final Logger log = LoggerFactory.getLogger(JobRunner.class);
    private static final String HOST = ManagementFactory.getRuntimeMXBean().getName();

    private final JobRunRepository repository;
    private final Clock clock;

    public JobRunner(JobRunRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /** 잠금을 잡고 돌렸으면 true, 다른 쪽이 돌고 있어 건너뛰었으면 false. 작업의 예외는 그대로 나간다. */
    public boolean runLocked(String jobName, Duration lockFor, Runnable work) {
        String full = UUID.randomUUID() + "@" + HOST;
        String owner = full.length() > 100 ? full.substring(0, 100) : full;
        Instant start = clock.instant();
        if (!repository.tryLock(jobName, owner, start, start.plus(lockFor))) {
            log.info("{}: 다른 실행이 잠금을 잡고 있어 건너뛴다", jobName);
            return false;
        }
        Instant finished = null;
        try {
            work.run();
            finished = clock.instant();
            return true;
        } finally {
            repository.release(jobName, owner, finished);
        }
    }
}
