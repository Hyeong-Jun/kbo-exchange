package com.kboexchange.domain.league.repository;

import com.kboexchange.domain.league.domain.LeagueInvite;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface LeagueInviteRepository extends JpaRepository<LeagueInvite, Long> {

    Optional<LeagueInvite> findByCode(String code);

    boolean existsByCode(String code);

    /** 탈퇴 삭제 배치용. 이 코드로 들어온 멤버의 invite_id 는 FK 가 NULL 로 비운다. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from LeagueInvite i where i.inviterUserId = :userId")
    int deleteByInviterUserId(@Param("userId") Long userId);
}
