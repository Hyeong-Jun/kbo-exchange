package com.kboexchange.domain.user.repository;

import com.kboexchange.domain.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByKakaoId(String kakaoId);

    boolean existsByKakaoId(String kakaoId);

    /** 어느 시각 전에 탈퇴한 사람들. 삭제 배치가 '어제까지 탈퇴한 사람'을 고를 때 쓴다. */
    List<User> findByWithdrawnAtBefore(Instant before);

    /**
     * 다른 사람의 invited_by 에서 이 사람을 지운다(MY-01 ④). 탈퇴 즉시 한 번, 삭제 배치에서 한 번 더.
     * 벌크 갱신이라 영속성 컨텍스트를 비우므로 이 뒤에 쓰는 엔티티는 다시 읽는다.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update User u set u.invitedBy = null where u.invitedBy = :userId")
    int clearInvitedBy(@Param("userId") Long userId);

    /** 탈퇴 삭제 배치의 마지막 단계. 남은 FK CASCADE(동의·세션 등)는 DB 가 처리한다. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from User u where u.id = :userId")
    int deleteUserById(@Param("userId") Long userId);
}
