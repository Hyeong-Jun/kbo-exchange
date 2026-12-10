package com.kboexchange.domain.user.repository;

import com.kboexchange.domain.user.domain.UserAgreement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface UserAgreementRepository extends JpaRepository<UserAgreement, Long> {

    List<UserAgreement> findByUserId(Long userId);

    /** 탈퇴 삭제 배치용. 동의 기록도 익명으로 남기지 않는다(docs/screens.md MY-01 ④). */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from UserAgreement a where a.userId = :userId")
    int deleteByUserId(@Param("userId") Long userId);
}
