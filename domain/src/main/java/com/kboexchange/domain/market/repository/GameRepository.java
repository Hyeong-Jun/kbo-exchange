package com.kboexchange.domain.market.repository;

import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.GameType;
import com.kboexchange.domain.market.domain.PostseasonRound;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface GameRepository extends JpaRepository<Game, Long> {

    /** 어느 날(한국 날짜)의 모든 경기. 시작 시각 순. 10개 구단 목록을 한 번에 그릴 때 쓴다. */
    List<Game> findByGameDateOrderByStartsAtAscIdAsc(LocalDate gameDate);

    /** 한 구단이 어느 날 치르는 경기(더블헤더면 둘). 시작 시각 순. */
    @Query("select g from Game g where g.gameDate = :date and (g.homeTeamId = :teamId or g.awayTeamId = :teamId) "
            + "order by g.startsAt asc, g.id asc")
    List<Game> findTeamGamesOn(@Param("teamId") Long teamId, @Param("date") LocalDate date);

    /** 한 구단의 어느 기간 경기. 최근 경기 목록용. 날짜·시각 내림차순. */
    @Query("select g from Game g where (g.homeTeamId = :teamId or g.awayTeamId = :teamId) "
            + "and g.gameDate between :from and :to order by g.gameDate desc, g.startsAt desc, g.id desc")
    List<Game> findTeamGamesBetween(@Param("teamId") Long teamId,
                                    @Param("from") LocalDate from,
                                    @Param("to") LocalDate to);

    /**
     * 경기 행을 잠그고 읽는다(SELECT ... FOR UPDATE). 정산과 운영자 수동 입력이 같은 경기를 두 번 정산하지 못하게 한다.
     * 트랜잭션 안에서만 부른다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from Game g where g.id = :id")
    Optional<Game> findByIdForUpdate(@Param("id") Long id);

    /** 출처 쪽 경기 ID로 찾는다. */
    Optional<Game> findBySourceAndSourceGameId(String source, String sourceGameId);

    /** 출처 쪽 경기 ID로 잠그고 읽는다. 수집기가 고칠 때 운영자 수동 입력·정산과 겹치지 않게 한다. 트랜잭션 안에서만. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from Game g where g.source = :source and g.sourceGameId = :sourceGameId")
    Optional<Game> findBySourceGameForUpdate(@Param("source") String source,
                                             @Param("sourceGameId") String sourceGameId);

    /** 종료됐는데 정산되지 않은 경기(점수가 이상한 것도 포함). 종료 시각 순. 정산 순서와 지연 알림에 쓴다. */
    List<Game> findByStatusAndSettledAtIsNullOrderByFinalAtAscIdAsc(GameStatus status);

    /**
     * 정산되지 않았고 상태가 excluded(종료·취소)가 아니며 시작 시각이 startedBefore 보다 앞인 경기. 시작 시각 순.
     * 경기 미종료 알림에 쓴다.
     */
    List<Game> findBySettledAtIsNullAndStatusNotInAndStartsAtBeforeOrderByStartsAtAscIdAsc(
            Collection<GameStatus> excluded, Instant startedBefore);

    /** 그 시즌에 시작 시각이 지난 그 종류(정규시즌) 경기가 있는지. 시즌 상태(개막 전/시즌 중) 판정. */
    boolean existsBySeasonYearAndGameTypeAndStartsAtLessThanEqual(int seasonYear, GameType gameType, Instant now);

    /** 그 시즌 어떤 라운드의 정산된 경기. 한국시리즈 4승(시즌 끝) 판정. */
    List<Game> findBySeasonYearAndPostseasonRoundAndSettledAtIsNotNull(int seasonYear, PostseasonRound round);

    /** 어떤 상태이면서 아직 정산되지 않은 경기(예: 중단된 경기). 날짜와 상관없이 마감을 이어 가는 데 쓴다. */
    List<Game> findByStatusAndSettledAtIsNull(GameStatus status);

    boolean existsByGameDateBetweenAndSettledAtIsNullAndStatusNot(LocalDate from, LocalDate to, GameStatus excluded);

    /** 한 구단의 가장 최근 결과가 난 경기(정산 완료 또는 취소). 마지막 경기 한 줄에 쓴다. */
    @Query("select g from Game g where (g.homeTeamId = :teamId or g.awayTeamId = :teamId) "
            + "and (g.settledAt is not null or g.status = com.kboexchange.domain.market.domain.GameStatus.CANCELED) "
            + "order by g.gameDate desc, g.startsAt desc, g.id desc limit 1")
    List<Game> findLastDecidedGame(@Param("teamId") Long teamId);
}
