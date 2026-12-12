package com.kboexchange.domain.market.repository;

import com.kboexchange.domain.market.domain.Team;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface TeamRepository extends JpaRepository<Team, Long> {

    /** 10개 구단을 기본 순서로. */
    List<Team> findAllByOrderBySortOrderAsc();

    /**
     * 구단 행을 ID 순서로 잠근다(SELECT ... FOR UPDATE). 같은 구단의 두 경기(더블헤더 1·2차전 등)를 동시에 정산해
     * 같은 '경기 전 기준가'를 두 번 읽지 않게 하는 줄 세우기용이다. 트랜잭션 안에서만 부른다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Team t where t.id in :ids order by t.id")
    List<Team> lockAll(@Param("ids") Collection<Long> ids);
}
