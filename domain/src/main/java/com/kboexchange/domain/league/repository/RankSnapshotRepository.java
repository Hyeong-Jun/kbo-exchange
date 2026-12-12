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

    /**
     * 리그의 마지막 정산 기준일. 어느 날짜(올해 1월 1일) 이후 것만 본다. 1월 1일 시즌 초기화 뒤 지난 시즌 스냅샷이
     * 새 시즌 순위로 보이지 않게 하기 위해서다. 없으면 empty(LIVE 계산으로 간다).
     */
    @Query("select max(s.kstDate) from RankSnapshot s where s.leagueId = :leagueId and s.kstDate >= :since")
    Optional<LocalDate> findLatestDateSince(@Param("leagueId") Long leagueId, @Param("since") LocalDate since);

    /** 그 날짜 스냅샷이 하나라도 있는지(리그 무관). 정산 배치가 빠진 스냅샷을 채울 때 본다. */
    boolean existsByKstDate(LocalDate kstDate);

    /** 그 리그·날짜 스냅샷을 지운다. 수동 정산 뒤 다시 찍을 때 먼저 지운다. */
    @Modifying(flushAutomatically = true)
    @Query("delete from RankSnapshot s where s.leagueId = :leagueId and s.kstDate = :kstDate")
    int deleteByLeagueIdAndKstDate(@Param("leagueId") Long leagueId, @Param("kstDate") LocalDate kstDate);

    /** 어느 날의 리그 순위표. 순위 순. */
    List<RankSnapshot> findByLeagueIdAndKstDateOrderByRankNoAsc(Long leagueId, LocalDate kstDate);

    /** 탈퇴 삭제 배치용. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from RankSnapshot s where s.userId = :userId")
    int deleteByUserId(@Param("userId") Long userId);
}
