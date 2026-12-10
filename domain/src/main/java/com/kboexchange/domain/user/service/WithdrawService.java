package com.kboexchange.domain.user.service;

import com.kboexchange.domain.league.domain.League;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.LeagueRole;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.domain.UserNotFoundException;
import com.kboexchange.domain.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 탈퇴 즉시 처리(docs/screens.md MY-01 ④, docs/api/home.md '탈퇴 처리'). 한 트랜잭션.
 *
 * <ol>
 *   <li>tb_users.withdrawn_at 을 찍는다. 그 순간부터 순위에서 빠진다.</li>
 *   <li>다른 사람의 invited_by 에서 이 사람을 지운다.</li>
 *   <li>리그장인 리그마다 가장 오래된 다른 멤버에게 넘긴다. 다른 멤버가 없으면 리그를 지운다(FK CASCADE 로 초대·멤버·보유·주문도).</li>
 * </ol>
 * 세션 삭제는 api 모듈(세션 저장소를 아는 쪽)이 이어서 한다. 거래 기록 삭제는 다음 날 {@link WithdrawnUserPurgeService}가 한다.
 */
@Service
public class WithdrawService {

    private static final Logger log = LoggerFactory.getLogger(WithdrawService.class);

    private final UserRepository userRepository;
    private final LeagueRepository leagueRepository;
    private final LeagueMemberRepository memberRepository;

    public WithdrawService(UserRepository userRepository,
                           LeagueRepository leagueRepository,
                           LeagueMemberRepository memberRepository) {
        this.userRepository = userRepository;
        this.leagueRepository = leagueRepository;
        this.memberRepository = memberRepository;
    }

    /**
     * @return 이번에 탈퇴 처리했으면 true, 이미 탈퇴한 사람이면 false(멱등. API 는 둘 다 204)
     * @throws UserNotFoundException 없는 사용자
     */
    @Transactional
    public boolean withdraw(Long userId, Instant now) {
        User user = userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        if (user.isWithdrawn()) {
            return false;
        }

        // 벌크 갱신은 영속성 컨텍스트를 비우므로 먼저 하고, 사용자는 다시 읽는다.
        userRepository.clearInvitedBy(userId);
        user = userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
        user.withdraw(now);

        for (League league : leagueRepository.findByOwnerUserId(userId)) {
            handOverOrDelete(league, user);
        }
        return true;
    }

    /** 리그장을 넘기거나, 넘길 사람이 없으면 리그를 지운다. */
    private void handOverOrDelete(League league, User leaving) {
        List<LeagueMember> members = memberRepository.findByLeagueIdOrderByJoinedAtAsc(league.getId());
        Map<Long, User> users = userRepository
                .findAllById(members.stream().map(LeagueMember::getUserId).toList())
                .stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        Optional<LeagueMember> successor = members.stream()
                .filter(m -> !m.getUserId().equals(leaving.getId()))
                .filter(m -> users.containsKey(m.getUserId()) && !users.get(m.getUserId()).isWithdrawn())
                .findFirst(); // joined_at 오름차순이라 첫 사람이 가장 오래된 멤버

        if (successor.isPresent()) {
            league.transferOwnershipTo(successor.get().getUserId());
            successor.get().changeRole(LeagueRole.OWNER);
            members.stream()
                    .filter(m -> m.getUserId().equals(leaving.getId()))
                    .forEach(m -> m.changeRole(LeagueRole.MEMBER));
            log.info("리그장 이전: leagueId={}, 새 리그장 userId={}", league.getId(), successor.get().getUserId());
            return;
        }

        // 혼자 남은 리그. 지우면 멤버·초대·보유·주문은 FK CASCADE 로 함께 지워진다.
        if (league.getId().equals(leaving.getLastLeagueId())) {
            leaving.rememberLastLeague(null);
        }
        leagueRepository.delete(league);
        log.info("혼자 남은 리그 삭제: leagueId={}", league.getId());
    }
}
