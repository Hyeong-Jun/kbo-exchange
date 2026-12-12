package com.kboexchange.analytics.job.service;

import com.kboexchange.analytics.job.domain.JobNames;
import com.kboexchange.analytics.job.repository.JobRunRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;

/** 배치 마지막 완료 시각 조회. 동의 화면의 deletionPending(아직 지우지 않음) 판정에 쓴다. */
@Service
public class JobRunQueryService {

    private final JobRunRepository repository;

    public JobRunQueryService(JobRunRepository repository) {
        this.repository = repository;
    }

    /** 철회 삭제 작업(04:00)이 마지막으로 끝난 시각. 한 번도 안 돌았으면 비어 있다. */
    public Optional<Instant> lastConsentPurgeFinishedAt() {
        return repository.lastFinishedAt(JobNames.ANALYTICS_CONSENT_PURGE);
    }
}
