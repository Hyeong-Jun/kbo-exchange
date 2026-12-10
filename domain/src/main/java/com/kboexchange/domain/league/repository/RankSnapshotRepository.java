package com.kboexchange.domain.league.repository;

import com.kboexchange.domain.league.domain.RankSnapshot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface RankSnapshotRepository extends JpaRepository<RankSnapshot, Long> {

    /** 리그의 마지막 정산 기준일. 스냅샷이 없으면 empty(LIVE 계산으로 간다). */
    @Query("select max(s.kstDate) from RankSnapshot s where s.leagueId = :leagueId")
    Optional<LocalDate> findLatestDate(@Param("leagueId") Long leagueId);

    /** 어느 날의 리그 순위표. 순위 순. */
    List<RankSnapshot> findByLeagueIdAndKstDateOrderByRankNoAsc(Long leagueId, LocalDate kstDate);

    /** 탈퇴 삭제 배치용. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from RankSnapshot s where s.userId = :userId")
    int deleteByUserId(@Param("userId") Long userId);
}
