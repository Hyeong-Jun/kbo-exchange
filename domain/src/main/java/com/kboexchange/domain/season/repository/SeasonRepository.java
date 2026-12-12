package com.kboexchange.domain.season.repository;

import com.kboexchange.domain.season.domain.Season;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SeasonRepository extends JpaRepository<Season, Integer> {

    /** 시즌 행을 잠그고 읽는다. 시즌 초기화가 두 번 돌지 않게 한다. 트랜잭션 안에서만 부른다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Season s where s.seasonYear = :year")
    Optional<Season> findByIdForUpdate(@Param("year") int seasonYear);
}
