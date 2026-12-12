package com.kboexchange.domain.settlement.repository;

import com.kboexchange.domain.settlement.domain.GameSettlement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface GameSettlementRepository extends JpaRepository<GameSettlement, Long> {

    Optional<GameSettlement> findByGameId(Long gameId);

    /** 여러 경기의 정산. 구단 상세 '최근 경기'의 주당 배당용. */
    List<GameSettlement> findByGameIdIn(Collection<Long> gameIds);

    /** 기간 안에서 가장 최근 정산 경기일. 홈 '어제 정산'은 올해(1/1~12/31) 안에서 찾는다. */
    @Query("select max(s.kstDate) from GameSettlement s where s.kstDate between :from and :to")
    Optional<LocalDate> findLatestKstDateBetween(@Param("from") LocalDate from, @Param("to") LocalDate to);
}
