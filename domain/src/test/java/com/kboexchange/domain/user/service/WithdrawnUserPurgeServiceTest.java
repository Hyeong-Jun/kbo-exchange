package com.kboexchange.domain.user.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.RankSnapshot;
import com.kboexchange.domain.league.dto.LeagueCreated;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.league.repository.RankSnapshotRepository;
import com.kboexchange.domain.league.service.LeagueService;
import com.kboexchange.domain.order.domain.OrderSide;
import com.kboexchange.domain.order.dto.PlaceOrderCommand;
import com.kboexchange.domain.order.service.OrderService;
import com.kboexchange.domain.market.GameFixture;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.settlement.domain.SettlementSource;
import com.kboexchange.domain.settlement.service.GameSettlementService;
import com.kboexchange.domain.user.domain.AgreementType;
import com.kboexchange.domain.user.domain.AnalyticsConsent;
import com.kboexchange.domain.user.domain.ConsentState;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.domain.UserAgreement;
import com.kboexchange.domain.user.repository.AnalyticsConsentRepository;
import com.kboexchange.domain.user.repository.UserAgreementRepository;
import com.kboexchange.domain.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 탈퇴 다음 날 삭제(docs/screens.md MY-01 완료 기준: 탈퇴 다음 날 그 사용자 ID로 찾히는 행이 거래 테이블에서 0개)를
 * 실제 DDL 위에서 확인한다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class WithdrawnUserPurgeServiceTest {

    @Autowired
    private WithdrawnUserPurgeService purgeService;
    @Autowired
    private WithdrawService withdrawService;
    @Autowired
    private LeagueService leagueService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private GameSettlementService settlementService;
    @Autowired
    private LoginLogService loginLogService;
    @Autowired
    private LeagueRepository leagueRepository;
    @Autowired
    private LeagueMemberRepository memberRepository;
    @Autowired
    private RankSnapshotRepository snapshotRepository;
    @Autowired
    private UserAgreementRepository agreementRepository;
    @Autowired
    private AnalyticsConsentRepository consentRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;

    private final List<Long> userIds = new ArrayList<>();
    private GameFixture fixture;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        fixture = new GameFixture(jdbc);
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
        for (Long id : userIds) {
            jdbc.sql("DELETE FROM tb_login_logs WHERE user_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_leagues WHERE owner_user_id = :id").param("id", id).update();
        }
        for (Long id : userIds) {
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", id).update();
        }
        userIds.clear();
    }

    private User newUser() {
        User user = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        userIds.add(user.getId());
        return user;
    }

    private long countWhere(String table, String column, Long value) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table + " WHERE " + column + " = :v").param("v", value)
                .query(Long.class).single();
    }

    private void buy(User user, Long leagueId, int qty) {
        orderService.place(new PlaceOrderCommand(user.getId(), leagueId, 1L, OrderSide.BUY, qty,
                UUID.randomUUID().toString(), null));
    }

    @Test
    @DisplayName("어제 탈퇴한 사람의 거래·동의·초대·스냅샷·사용자 행을 모두 지우고 로그인 기록만 남긴다. 당일 탈퇴자는 아직 지우지 않는다")
    void purgesYesterdayWithdrawnUser() {
        User owner = newUser();
        User leaver = newUser();
        User invitedByLeaver = newUser();
        LeagueCreated created = leagueService.create(owner.getId(), "삭제 리그");
        leagueService.join(leaver.getId(), created.inviteCode());
        String leaverCode = leagueService.createInvite(leaver.getId(), created.leagueId()).inviteCode();
        leagueService.join(invitedByLeaver.getId(), leaverCode);
        buy(leaver, created.leagueId(), 10);
        orderService.place(new PlaceOrderCommand(leaver.getId(), created.leagueId(), 1L, OrderSide.BUY, 1_000,
                UUID.randomUUID().toString(), null)); // 잔액 부족 거절도 저장된다
        agreementRepository.save(new UserAgreement(leaver.getId(), AgreementType.TERMS, "2026-12-01", clock.instant()));
        consentRepository.save(new AnalyticsConsent(leaver.getId(), ConsentState.ON, clock.instant()));
        LeagueMember leaverMember = memberRepository.findByLeagueIdAndUserId(created.leagueId(), leaver.getId()).orElseThrow();
        snapshotRepository.save(new RankSnapshot(created.leagueId(), leaver.getId(), leaverMember.getId(),
                KoreaTime.dateOf(clock.instant()), 1_000_000, new BigDecimal("0.00"), 1, clock.instant()));
        loginLogService.record(leaver.getId(), "203.0.113.10");
        // 떠난 사람이 들고 있던 LG 가 이겨 정산 내역(배당)이 생겼다.
        Instant started = clock.instant().minus(Duration.ofHours(3));
        long gameId = fixture.game(KoreaTime.dateOf(clock.instant()), started, 1L, 2L, 0, GameStatus.FINAL, 4, 1,
                started.plus(Duration.ofHours(3)), null);
        settlementService.settle(gameId, SettlementSource.COLLECTOR, null, clock.instant());
        assertThat(countWhere("tb_member_settlements", "user_id", leaver.getId())).isEqualTo(1);

        Instant now = clock.instant();
        withdrawService.withdraw(leaver.getId(), now);

        // 당일: 아직 지우지 않는다.
        WithdrawnUserPurgeService.Result sameDay = purgeService.purgeExpired(now);
        assertThat(sameDay.purged()).isZero();
        assertThat(userRepository.findById(leaver.getId())).isPresent();

        // 다음 날 03:30 KST 에 해당하는 시각.
        Instant nextDay = KoreaTime.startOfDay(now).plus(Duration.ofDays(1)).plus(Duration.ofHours(3)).plus(Duration.ofMinutes(30));
        WithdrawnUserPurgeService.Result result = purgeService.purgeExpired(nextDay);

        assertThat(result.purged()).isEqualTo(1);
        assertThat(result.skipped()).isZero();
        assertThat(userRepository.findById(leaver.getId())).isEmpty();
        assertThat(countWhere("tb_orders", "user_id", leaver.getId())).isZero();
        assertThat(countWhere("tb_holdings", "league_member_id", leaverMember.getId())).isZero();
        assertThat(countWhere("tb_league_members", "user_id", leaver.getId())).isZero();
        assertThat(countWhere("tb_rank_snapshots", "user_id", leaver.getId())).isZero();
        assertThat(countWhere("tb_member_settlements", "user_id", leaver.getId())).isZero();
        assertThat(countWhere("tb_league_invites", "inviter_user_id", leaver.getId())).isZero();
        assertThat(countWhere("tb_user_agreements", "user_id", leaver.getId())).isZero();
        assertThat(countWhere("tb_analytics_consent", "user_id", leaver.getId())).isZero();
        // 로그인 기록은 3개월 보관이라 남는다.
        assertThat(countWhere("tb_login_logs", "user_id", leaver.getId())).isEqualTo(1);

        // 리그와 다른 멤버는 그대로. 떠난 사람의 초대로 들어온 멤버의 invite_id 와 invited_by 는 비워진다.
        assertThat(leagueRepository.findById(created.leagueId())).isPresent();
        assertThat(memberRepository.countByLeagueId(created.leagueId())).isEqualTo(2);
        LeagueMember invited = memberRepository.findByLeagueIdAndUserId(created.leagueId(), invitedByLeaver.getId()).orElseThrow();
        assertThat(invited.getInviteId()).isNull();
        assertThat(userRepository.findById(invitedByLeaver.getId()).orElseThrow().getInvitedBy()).isNull();
    }

    @Test
    @DisplayName("아직 리그장인 사용자는 건너뛰고(경고), 나머지는 계속 지운다")
    void skipsUserWhoStillOwnsLeague() {
        User stillOwner = newUser();
        User plain = newUser();
        leagueService.create(stillOwner.getId(), "넘기지 않은 리그");
        LocalDateTime yesterday = LocalDateTime.ofInstant(clock.instant().minus(Duration.ofDays(1)), ZoneOffset.UTC);
        // 즉시 단계를 거치지 않고 withdrawn_at 만 찍힌 비정상 상태를 흉내 낸다.
        jdbc.sql("UPDATE tb_users SET withdrawn_at = :at WHERE id IN (:a, :b)")
                .param("at", yesterday).param("a", stillOwner.getId()).param("b", plain.getId()).update();

        WithdrawnUserPurgeService.Result result = purgeService.purgeExpired(clock.instant());

        assertThat(result.purged()).isEqualTo(1);
        assertThat(result.skipped()).isEqualTo(1);
        assertThat(userRepository.findById(stillOwner.getId())).isPresent();
        assertThat(userRepository.findById(plain.getId())).isEmpty();
    }

    @Test
    @DisplayName("탈퇴하지 않은 사람은 건드리지 않는다")
    void leavesActiveUsersAlone() {
        User active = newUser();
        LeagueCreated created = leagueService.create(active.getId(), "활동 리그");
        buy(active, created.leagueId(), 1);

        purgeService.purgeExpired(clock.instant().plus(Duration.ofDays(3)));

        assertThat(userRepository.findById(active.getId())).isPresent();
        assertThat(countWhere("tb_orders", "user_id", active.getId())).isEqualTo(1);
    }
}
