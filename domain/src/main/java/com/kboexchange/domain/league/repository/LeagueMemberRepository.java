package com.kboexchange.domain.league.repository;

import com.kboexchange.domain.league.domain.LeagueMember;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LeagueMemberRepository extends JpaRepository<LeagueMember, Long> {

    Optional<LeagueMember> findByLeagueIdAndUserId(Long leagueId, Long userId);

    boolean existsByLeagueIdAndUserId(Long leagueId, Long userId);

    long countByLeagueId(Long leagueId);

    /** 한 사람이 들어간 리그들. 들어간 순서. */
    List<LeagueMember> findByUserIdOrderByJoinedAtAsc(Long userId);

    /** 리그의 멤버들. 들어온 순서. */
    List<LeagueMember> findByLeagueIdOrderByJoinedAtAsc(Long leagueId);
}
