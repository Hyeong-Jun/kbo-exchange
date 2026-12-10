package com.kboexchange.domain.market.repository;

import com.kboexchange.domain.market.domain.TeamPrice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TeamPriceRepository extends JpaRepository<TeamPrice, Long> {

    /** 그 구단의 가장 최근 두 행(지금 기준가와 직전 행). 등락은 이 둘의 차이다. */
    List<TeamPrice> findTop2ByTeamIdOrderByIdDesc(Long teamId);

    /** 시즌 추이용. 개막가부터 시간 순. */
    List<TeamPrice> findByTeamIdOrderByIdAsc(Long teamId);

    /** 어느 경기들이 만든 가격 행. 최근 경기 목록의 변동률에 쓴다. */
    List<TeamPrice> findByTeamIdAndGameIdIn(Long teamId, List<Long> gameIds);

    Optional<TeamPrice> findByTeamIdAndGameId(Long teamId, Long gameId);

    /** 마지막으로 정산된 경기일(개막가 제외). 시세 화면의 '기준 시각'. */
    @Query("select max(p.priceDate) from TeamPrice p where p.gameId is not null")
    Optional<LocalDate> findLastSettledPriceDate();
}
