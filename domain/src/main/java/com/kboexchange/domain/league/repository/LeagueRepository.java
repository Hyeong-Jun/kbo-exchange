package com.kboexchange.domain.league.repository;

import com.kboexchange.domain.league.domain.League;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface LeagueRepository extends JpaRepository<League, Long> {

    /**
     * 리그 행을 잠그고 읽는다(SELECT ... FOR UPDATE).
     * 참여 처리에서 쓴다: 정원 확인과 멤버 추가 사이에 다른 사람이 끼어들어 정원을 넘기지 못하게,
     * 같은 리그에 들어오는 요청은 리그 행 하나를 두고 줄을 선다. 트랜잭션 안에서만 부른다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from League l where l.id = :id")
    Optional<League> findByIdForUpdate(@Param("id") Long id);

    /** 이 사람이 리그장인 리그들. 탈퇴 때 넘기거나 지울 대상. */
    List<League> findByOwnerUserId(Long ownerUserId);

    /** 삭제 배치가 지우기 전에 확인한다. 아직 리그장이면 tb_leagues.owner_user_id FK(RESTRICT)에 걸린다. */
    boolean existsByOwnerUserId(Long ownerUserId);
}
