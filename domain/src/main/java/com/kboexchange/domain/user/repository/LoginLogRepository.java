package com.kboexchange.domain.user.repository;

import com.kboexchange.domain.user.domain.LoginLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface LoginLogRepository extends JpaRepository<LoginLog, Long> {

    List<LoginLog> findByUserIdOrderByLoggedInAtDesc(Long userId);

    /** 기준 시각보다 앞선 기록을 지운다. 보관 기간(3개월)이 지난 행을 batch가 매일 지울 때 쓴다. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("DELETE FROM LoginLog l WHERE l.loggedInAt < :before")
    int deleteByLoggedInAtBefore(@Param("before") Instant before);
}
