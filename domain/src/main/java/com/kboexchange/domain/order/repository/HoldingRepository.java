package com.kboexchange.domain.order.repository;

import com.kboexchange.domain.order.domain.Holding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface HoldingRepository extends JpaRepository<Holding, Long> {

    Optional<Holding> findByLeagueMemberIdAndTeamId(Long leagueMemberId, Long teamId);

    /** 한 멤버의 모든 보유. 시세 목록의 '보유' 표시용. */
    List<Holding> findByLeagueMemberId(Long leagueMemberId);

    /** 리그 전원의 보유. 순위 계산(총자산)용. */
    List<Holding> findByLeagueMemberIdIn(Collection<Long> leagueMemberIds);

    /** 어느 구단들을 1주 이상 들고 있는 모든 리그의 보유. 정산(배당·평가액 변화)용. */
    List<Holding> findByTeamIdInAndQtyGreaterThan(Collection<Long> teamIds, int qtyExclusive);

    /** 시즌 초기화: 모든 보유를 지운다. */
    @Modifying(flushAutomatically = true)
    @Query("delete from Holding h")
    int deleteAllHoldings();

    /** 탈퇴 삭제 배치용. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from Holding h where h.leagueMemberId in :leagueMemberIds")
    int deleteByLeagueMemberIdIn(@Param("leagueMemberIds") Collection<Long> leagueMemberIds);
}
