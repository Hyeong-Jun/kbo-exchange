package com.kboexchange.domain.league.repository;

import com.kboexchange.domain.league.domain.LeagueMember;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LeagueMemberRepository extends JpaRepository<LeagueMember, Long> {

    Optional<LeagueMember> findByLeagueIdAndUserId(Long leagueId, Long userId);

    /**
     * 멤버 행을 잠그고 읽는다(SELECT ... FOR UPDATE). 주문 처리에서 쓴다:
     * 같은 사람의 동시 주문이 잔고를 두 번 쓰지 못하게 멤버 행 하나를 두고 줄을 선다. 트랜잭션 안에서만 부른다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from LeagueMember m where m.leagueId = :leagueId and m.userId = :userId")
    Optional<LeagueMember> findByLeagueIdAndUserIdForUpdate(@Param("leagueId") Long leagueId,
                                                            @Param("userId") Long userId);

    /**
     * 여러 멤버 행을 ID 순서로 잠그고 읽는다. 정산이 배당을 넣을 때 쓴다. 주문과 같은 행을 두고 줄을 서므로
     * 주문 중인 사람의 현금을 덮어쓰지 않는다. 트랜잭션 안에서만 부른다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from LeagueMember m where m.id in :ids order by m.id")
    List<LeagueMember> findAllByIdInForUpdate(@Param("ids") Collection<Long> ids);

    /** 시즌 초기화: 모든 멤버의 현금과 시작 자금을 새 시즌 시작 자금으로 돌린다. */
    @Modifying(flushAutomatically = true)
    @Query("update LeagueMember m set m.cash = :initialCash, m.initialCash = :initialCash")
    int resetAllCash(@Param("initialCash") long initialCash);

    boolean existsByLeagueIdAndUserId(Long leagueId, Long userId);

    long countByLeagueId(Long leagueId);

    /** 한 사람이 들어간 리그들. 들어간 순서. */
    List<LeagueMember> findByUserIdOrderByJoinedAtAsc(Long userId);

    /** 리그의 멤버들. 들어온 순서. */
    List<LeagueMember> findByLeagueIdOrderByJoinedAtAsc(Long leagueId);

    /** 탈퇴 삭제 배치용. 보유·주문은 FK CASCADE 로 함께 지워지지만 배치는 먼저 명시적으로 지운다. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from LeagueMember m where m.userId = :userId")
    int deleteByUserId(@Param("userId") Long userId);
}
