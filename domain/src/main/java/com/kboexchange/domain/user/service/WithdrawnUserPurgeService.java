package com.kboexchange.domain.user.service;

import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.repository.LeagueInviteRepository;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.league.repository.RankSnapshotRepository;
import com.kboexchange.domain.order.repository.HoldingRepository;
import com.kboexchange.domain.order.repository.OrderRepository;
import com.kboexchange.domain.settlement.repository.MemberSettlementRepository;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.repository.AnalyticsConsentRepository;
import com.kboexchange.domain.user.repository.UserAgreementRepository;
import com.kboexchange.domain.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

/**
 * 탈퇴 다음 날 삭제(docs/screens.md MY-01 ④, docs/api/home.md '다음 날 배치').
 *
 * <p>어제까지(한국 날짜) 탈퇴한 사용자마다 트랜잭션 하나로 거래 기록과 동의 기록을 지우고 마지막에 사용자 행을 지운다.
 * 한 사람이 실패해도(예: 아직 리그장) 다른 사람은 계속 지운다. 익명으로 남기지 않는다.
 * 로그인 기록(tb_login_logs)은 건드리지 않는다. {@link LoginLogService}가 3개월 뒤 지운다.
 * 분석 테이블(7단계)은 analytics 모듈이 지운다. batch 의 WithdrawnUserPurgeJob 이 이 서비스보다 먼저 부른다
 * (domain 은 analytics 를 모른다, docs/api/analytics.md '모듈과 의존').
 */
@Service
public class WithdrawnUserPurgeService {

    private static final Logger log = LoggerFactory.getLogger(WithdrawnUserPurgeService.class);

    private final UserRepository userRepository;
    private final LeagueRepository leagueRepository;
    private final LeagueMemberRepository memberRepository;
    private final LeagueInviteRepository inviteRepository;
    private final RankSnapshotRepository snapshotRepository;
    private final HoldingRepository holdingRepository;
    private final OrderRepository orderRepository;
    private final MemberSettlementRepository memberSettlementRepository;
    private final AnalyticsConsentRepository analyticsConsentRepository;
    private final UserAgreementRepository agreementRepository;
    private final TransactionTemplate transactionTemplate;

    public WithdrawnUserPurgeService(UserRepository userRepository,
                                     LeagueRepository leagueRepository,
                                     LeagueMemberRepository memberRepository,
                                     LeagueInviteRepository inviteRepository,
                                     RankSnapshotRepository snapshotRepository,
                                     HoldingRepository holdingRepository,
                                     OrderRepository orderRepository,
                                     MemberSettlementRepository memberSettlementRepository,
                                     AnalyticsConsentRepository analyticsConsentRepository,
                                     UserAgreementRepository agreementRepository,
                                     PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.leagueRepository = leagueRepository;
        this.memberRepository = memberRepository;
        this.inviteRepository = inviteRepository;
        this.snapshotRepository = snapshotRepository;
        this.holdingRepository = holdingRepository;
        this.orderRepository = orderRepository;
        this.memberSettlementRepository = memberSettlementRepository;
        this.analyticsConsentRepository = analyticsConsentRepository;
        this.agreementRepository = agreementRepository;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** 지운 사용자 수와 건너뛴 사용자 수. */
    public record Result(int purged, int skipped) {
    }

    /**
     * 기준 시각의 한국 날짜 00:00 전에 탈퇴한 사용자를 모두 지운다. batch 가 매일 부른다.
     * 당일 탈퇴자는 아직 지우지 않는다(처리방침 '탈퇴하면 다음 날 지웁니다').
     */
    public Result purgeExpired(Instant now) {
        Instant cutoff = KoreaTime.startOfDay(now);
        List<User> targets = userRepository.findByWithdrawnAtBefore(cutoff);
        int purged = 0;
        int skipped = 0;
        for (User target : targets) {
            if (purgeOne(target.getId())) {
                purged++;
            } else {
                skipped++;
            }
        }
        return new Result(purged, skipped);
    }

    /** 사용자 한 명을 트랜잭션 하나로 지운다. 실패하면 그 사람만 되돌리고 false. */
    public boolean purgeOne(Long userId) {
        try {
            return Boolean.TRUE.equals(transactionTemplate.execute(status -> erase(userId)));
        } catch (DataAccessException e) {
            log.warn("탈퇴 사용자 삭제 실패, 다음 날 다시 시도: userId={}, 원인={}", userId, e.getMostSpecificCause().getMessage());
            return false;
        }
    }

    private boolean erase(Long userId) {
        // 즉시 단계에서 리그장을 넘겼어야 한다. 아직 리그장이면 tb_leagues.owner_user_id(RESTRICT)에 걸리므로 건너뛴다.
        if (leagueRepository.existsByOwnerUserId(userId)) {
            log.warn("아직 리그장인 사용자는 지우지 않는다: userId={}", userId);
            return false;
        }
        List<Long> memberIds = memberRepository.findByUserIdOrderByJoinedAtAsc(userId).stream()
                .map(LeagueMember::getId)
                .toList();

        // 순서: 자식 → 부모. 보유·주문·멤버는 사용자 FK CASCADE 로도 지워지지만, 무엇을 지우는지 코드에 남긴다.
        orderRepository.deleteByUserId(userId);
        memberSettlementRepository.deleteByUserId(userId); // 배당·평가액 변화도 거래 기록이다
        if (!memberIds.isEmpty()) {
            holdingRepository.deleteByLeagueMemberIdIn(memberIds);
        }
        snapshotRepository.deleteByUserId(userId);
        memberRepository.deleteByUserId(userId);
        inviteRepository.deleteByInviterUserId(userId); // 이 코드로 들어온 멤버의 invite_id 는 FK 가 NULL 로
        analyticsConsentRepository.deleteByUserId(userId);
        agreementRepository.deleteByUserId(userId);
        userRepository.clearInvitedBy(userId); // 즉시 단계에서 비웠지만, 그 뒤 생긴 참조가 있으면 한 번 더
        int deleted = userRepository.deleteUserById(userId);
        log.info("탈퇴 사용자 삭제: userId={}, 멤버 행 {}개", userId, memberIds.size());
        return deleted == 1;
    }
}
