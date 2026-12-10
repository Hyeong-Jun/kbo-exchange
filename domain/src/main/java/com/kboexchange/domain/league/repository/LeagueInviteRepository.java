package com.kboexchange.domain.league.repository;

import com.kboexchange.domain.league.domain.LeagueInvite;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface LeagueInviteRepository extends JpaRepository<LeagueInvite, Long> {

    Optional<LeagueInvite> findByCode(String code);

    boolean existsByCode(String code);
}
