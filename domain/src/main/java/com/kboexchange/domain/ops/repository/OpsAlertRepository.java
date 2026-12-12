package com.kboexchange.domain.ops.repository;

import com.kboexchange.domain.ops.domain.OpsAlert;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OpsAlertRepository extends JpaRepository<OpsAlert, Long> {

    boolean existsByDedupKey(String dedupKey);

    Optional<OpsAlert> findByDedupKey(String dedupKey);

    /** 아직 못 보냈고 시도 횟수가 남은 알림. 오래된 순. */
    List<OpsAlert> findBySentAtIsNullAndAttemptsLessThanOrderByIdAsc(int maxAttempts);
}
