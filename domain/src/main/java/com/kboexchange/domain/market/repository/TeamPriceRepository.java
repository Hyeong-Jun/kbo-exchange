package com.kboexchange.domain.market.repository;

import com.kboexchange.domain.market.domain.TeamPrice;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TeamPriceRepository extends JpaRepository<TeamPrice, Long> {

    /** 그 구단의 가장 최근 두 행(지금 기준가와 직전 행). 등락은 이 둘의 차이다. */
    List<TeamPrice> findTop2ByTeamIdOrderByIdDesc(Long teamId);

    /** 어느 경기들이 만든 가격 행. 최근 경기 목록의 변동률에 쓴다. */
    List<TeamPrice> findByTeamIdAndGameIdIn(Long teamId, List<Long> gameIds);

    Optional<TeamPrice> findByTeamIdAndGameId(Long teamId, Long gameId);

    /** 그 구단의 가장 최근 행(지금 기준가). */
    Optional<TeamPrice> findFirstByTeamIdOrderByIdDesc(Long teamId);

    /**
     * 정산의 '경기 전 기준가'. 가장 최근 행을 잠그며 읽는다(SELECT ... FOR UPDATE).
     * 잠금 읽기는 트랜잭션의 읽기 스냅샷이 아니라 최신 커밋 값을 읽는다. 그래서 정산 트랜잭션이 앞서 다른 것을 읽어
     * 스냅샷이 이미 만들어졌어도(REPEATABLE READ), 그사이 커밋된 같은 구단 앞 경기의 새 기준가에서 시작한다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<TeamPrice> findTopByTeamIdOrderByIdDesc(Long teamId);

    /** 시즌 추이용. 그 시즌 개막가부터 시간 순. */
    List<TeamPrice> findByTeamIdAndSeasonYearOrderByIdAsc(Long teamId, int seasonYear);

    /** 지금 시즌 = 가격 행 중 가장 큰 시즌 연도. 1월 1일 초기화가 새 시즌 개막가를 넣으면 바뀐다. */
    @Query("select max(p.seasonYear) from TeamPrice p")
    Optional<Integer> findCurrentSeasonYear();

    /** 그 시즌의 개막가 행이 있는지. 시즌 초기화를 두 번 하지 않기 위한 확인. */
    boolean existsBySeasonYearAndGameIdIsNull(int seasonYear);

    /** 모든 구단의 지금 기준가(구단마다 가장 최근 행). 총자산·순위 계산용. 쿼리 한 번. */
    @Query("select p from TeamPrice p where p.id in (select max(p2.id) from TeamPrice p2 group by p2.teamId)")
    List<TeamPrice> findLatestPerTeam();

    /** 그 시즌에서 마지막으로 정산된 경기일(개막가 제외). 시세 화면의 '기준 시각'. */
    @Query("select max(p.priceDate) from TeamPrice p where p.gameId is not null and p.seasonYear = :seasonYear")
    Optional<LocalDate> findLastSettledPriceDate(@Param("seasonYear") int seasonYear);
}
