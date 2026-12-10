package com.kboexchange.domain.market.repository;

import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.domain.GameStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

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

    /** 그 시즌 연도에 경기가 하나라도 있는지. 홈의 개막 전/시즌 중 구분(시즌 구분이 정해지기 전 임시 기준). */
    boolean existsBySeasonYear(int seasonYear);

    /** 어떤 상태이면서 아직 정산되지 않은 경기(예: 중단된 경기). 날짜와 상관없이 마감을 이어 가는 데 쓴다. */
    List<Game> findByStatusAndSettledAtIsNull(GameStatus status);

    /** 한 구단의 가장 최근 결과가 난 경기(정산 완료 또는 취소). 마지막 경기 한 줄에 쓴다. */
    @Query("select g from Game g where (g.homeTeamId = :teamId or g.awayTeamId = :teamId) "
            + "and (g.settledAt is not null or g.status = com.kboexchange.domain.market.domain.GameStatus.CANCELED) "
            + "order by g.gameDate desc, g.startsAt desc, g.id desc limit 1")
    List<Game> findLastDecidedGame(@Param("teamId") Long teamId);
}
