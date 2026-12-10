package com.kboexchange.domain.user.repository;

import com.kboexchange.domain.user.domain.AnalyticsConsent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AnalyticsConsentRepository extends JpaRepository<AnalyticsConsent, Long> {

    /** 탈퇴 삭제 배치용. 기본키가 user_id 다. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from AnalyticsConsent c where c.userId = :userId")
    int deleteByUserId(@Param("userId") Long userId);
}
