package com.kboexchange.domain.market.repository;

import com.kboexchange.domain.market.domain.Team;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TeamRepository extends JpaRepository<Team, Long> {

    /** 10개 구단을 기본 순서로. */
    List<Team> findAllByOrderBySortOrderAsc();
}
