package com.kboexchange.domain.settlement.repository;

import com.kboexchange.domain.settlement.domain.MemberSettlement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface MemberSettlementRepository extends JpaRepository<MemberSettlement, Long> {

    /** 한 멤버가 어느 경기일에 정산으로 받은 내역(평가액 변화, 배당). 홈 '어제 정산'. */
    @Query("select m from MemberSettlement m where m.leagueMemberId = :memberId and m.settlement.kstDate = :kstDate")
    List<MemberSettlement> findByMemberAndKstDate(@Param("memberId") Long leagueMemberId,
                                                  @Param("kstDate") LocalDate kstDate);

    /** 한 정산의 멤버별 내역. */
    @Query("select m from MemberSettlement m where m.settlement.id = :settlementId order by m.id")
    List<MemberSettlement> findBySettlementId(@Param("settlementId") Long settlementId);

    /** 탈퇴 삭제 배치용. 배당은 거래 기록이다. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from MemberSettlement m where m.userId = :userId")
    int deleteByUserId(@Param("userId") Long userId);
}
