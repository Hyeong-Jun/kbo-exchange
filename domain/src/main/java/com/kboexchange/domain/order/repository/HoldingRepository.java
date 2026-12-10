package com.kboexchange.domain.order.repository;

import com.kboexchange.domain.order.domain.Holding;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface HoldingRepository extends JpaRepository<Holding, Long> {

    Optional<Holding> findByLeagueMemberIdAndTeamId(Long leagueMemberId, Long teamId);

    /** 한 멤버의 모든 보유. 시세 목록의 '보유' 표시용. */
    List<Holding> findByLeagueMemberId(Long leagueMemberId);
}
