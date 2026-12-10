package com.kboexchange.domain.league.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.domain.League;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import com.kboexchange.domain.league.domain.RankBasis;
import com.kboexchange.domain.league.domain.RankSnapshot;
import com.kboexchange.domain.league.dto.LeagueCreated;
import com.kboexchange.domain.league.dto.LeagueRanking;
import com.kboexchange.domain.league.dto.RankingView;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.league.repository.RankSnapshotRepository;
import com.kboexchange.domain.market.GameFixture;
import com.kboexchange.domain.order.domain.OrderSide;
import com.kboexchange.domain.order.dto.PlaceOrderCommand;
import com.kboexchange.domain.order.service.OrderService;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 리그 순위 규칙(docs/screens.md LEG-01, docs/api/home.md '순위 응답')을 실제 DDL 위에서 확인한다.
 * 기준가는 V4 seed 개막가 10,000P. 기준가 변동은 tb_team_prices 에 행을 직접 넣어 흉내 낸다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class RankingServiceTest {

    private static final long LG = 1;
    private static final long SSG = 3;

    @Autowired
    private RankingService rankingService;
    @Autowired
    private LeagueService leagueService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private LeagueRepository leagueRepository;
    @Autowired
    private LeagueMemberRepository memberRepository;
    @Autowired
    private RankSnapshotRepository snapshotRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;

    private GameFixture fixture;
    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> leagueIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        fixture = new GameFixture(jdbc);
    }

    @AfterEach
    void cleanUp() {
        fixture.cleanUp();
        // 리그를 지우면 멤버·보유·주문·스냅샷은 FK CASCADE 로 함께 지워진다.
        for (Long id : leagueIds) {
            jdbc.sql("DELETE FROM tb_leagues WHERE id = :id").param("id", id).update();
        }
        for (Long id : userIds) {
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", id).update();
        }
        leagueIds.clear();
        userIds.clear();
    }

    private User newUser() {
        User user = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        userIds.add(user.getId());
        return user;
    }

    private LeagueCreated newLeague(User owner) {
        LeagueCreated created = leagueService.create(owner.getId(), "순위 테스트");
        leagueIds.add(created.leagueId());
        return created;
    }

    private void buy(User user, Long leagueId, long teamId, int qty) {
        orderService.place(new PlaceOrderCommand(user.getId(), leagueId, teamId, OrderSide.BUY, qty,
                UUID.randomUUID().toString(), null));
    }

    /** 정산을 흉내 낸다: 그 구단의 기준가 행을 하나 더 넣어 지금 기준가를 바꾼다. */
    private void priceBecomes(long teamId, long price) {
        fixture.price(teamId, KoreaTime.dateOf(clock.instant()), null, price, BigDecimal.valueOf(2.00));
    }

    private void markWithdrawn(User user) {
        jdbc.sql("UPDATE tb_users SET withdrawn_at = :at WHERE id = :id")
                .param("at", LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC))
                .param("id", user.getId())
                .update();
    }

    private LeagueMember memberOf(Long leagueId, User user) {
        return memberRepository.findByLeagueIdAndUserId(leagueId, user.getId()).orElseThrow();
    }

    // ---- LIVE ----

    @Test
    @DisplayName("스냅샷이 없으면 지금 현금·보유·기준가로 수익률을 계산해 내림차순으로 세운다(LIVE)")
    void liveRankingOrdersByReturnPct() {
        User owner = newUser();
        User friend = newUser();
        LeagueCreated created = newLeague(owner);
        leagueService.join(friend.getId(), created.inviteCode());

        buy(owner, created.leagueId(), LG, 10);   // 10주 × 10,000 = 100,000
        buy(friend, created.leagueId(), LG, 50);  // 50주
        priceBecomes(LG, 10_200);                 // +2%

        RankingView view = rankingService.ranking(owner.getId(), created.leagueId());

        assertThat(view.ranking().basis()).isEqualTo(RankBasis.LIVE);
        assertThat(view.ranking().asOf()).isNull();
        assertThat(view.myUserId()).isEqualTo(owner.getId());
        assertThat(view.league().memberCount()).isEqualTo(2);
        assertThat(view.league().maxMembers()).isEqualTo(20);

        List<LeagueRanking.Row> rows = view.ranking().rows();
        assertThat(rows).hasSize(2);
        // friend: 500,000 + 50×10,200 = 1,010,000 → 1.00%. owner: 900,000 + 10×10,200 = 1,002,000 → 0.20%
        assertThat(rows.get(0).rank()).isEqualTo(1);
        assertThat(rows.get(0).userId()).isEqualTo(friend.getId());
        assertThat(rows.get(0).returnPct()).isEqualByComparingTo("1.00");
        assertThat(rows.get(0).rankChange()).isNull();
        assertThat(rows.get(1).rank()).isEqualTo(2);
        assertThat(rows.get(1).userId()).isEqualTo(owner.getId());
        assertThat(rows.get(1).returnPct()).isEqualByComparingTo("0.20");
    }

    @Test
    @DisplayName("동률이면 먼저 들어온 사람이 위다")
    void tieBreaksByJoinedAt() {
        User owner = newUser();
        User friend = newUser();
        LeagueCreated created = newLeague(owner);
        leagueService.join(friend.getId(), created.inviteCode());

        List<LeagueRanking.Row> rows = rankingService.ranking(friend.getId(), created.leagueId()).ranking().rows();

        assertThat(rows).extracting(LeagueRanking.Row::returnPct).allSatisfy(p -> assertThat(p).isEqualByComparingTo("0.00"));
        assertThat(rows.get(0).userId()).isEqualTo(owner.getId());
        assertThat(rows.get(1).userId()).isEqualTo(friend.getId());
        assertThat(rows.get(0).joinedAt()).isBeforeOrEqualTo(rows.get(1).joinedAt());
    }

    @Test
    @DisplayName("탈퇴한 멤버는 순위와 멤버 수에서 즉시 빠지고, 혼자 남으면 내 행 하나만 온다")
    void withdrawnMembersAreExcluded() {
        User owner = newUser();
        User friend = newUser();
        LeagueCreated created = newLeague(owner);
        leagueService.join(friend.getId(), created.inviteCode());
        markWithdrawn(friend);

        RankingView view = rankingService.ranking(owner.getId(), created.leagueId());

        assertThat(view.league().memberCount()).isEqualTo(1);
        assertThat(view.ranking().rows()).hasSize(1);
        assertThat(view.ranking().rows().get(0).userId()).isEqualTo(owner.getId());
        assertThat(view.ranking().rows().get(0).rank()).isEqualTo(1);
    }

    @Test
    @DisplayName("멤버가 아니면 거절한다")
    void rejectsNonMember() {
        User owner = newUser();
        User stranger = newUser();
        LeagueCreated created = newLeague(owner);

        assertThatThrownBy(() -> rankingService.ranking(stranger.getId(), created.leagueId()))
                .isInstanceOf(NotLeagueMemberException.class);
    }

    @Test
    @DisplayName("총자산 = 현금 + Σ(보유 × 기준가), 수익률은 소수 둘째 자리 반올림")
    void valuation() {
        User owner = newUser();
        LeagueCreated created = newLeague(owner);
        buy(owner, created.leagueId(), LG, 3);    // 30,000
        buy(owner, created.leagueId(), SSG, 7);   // 70,000 → 현금 900,000
        priceBecomes(LG, 10_333);                 // 3 × 10,333 = 30,999

        RankingService.Valuation v = rankingService.valuationOf(memberOf(created.leagueId(), owner));

        assertThat(v.holdingsValue()).isEqualTo(30_999 + 70_000);
        assertThat(v.totalAssets()).isEqualTo(900_000 + 100_999);
        // (1,000,999 − 1,000,000) ÷ 1,000,000 × 100 = 0.0999 → 0.10
        assertThat(v.returnPct()).isEqualByComparingTo("0.10");
        assertThat(RankingService.returnPct(1_000_000, 0)).isEqualByComparingTo("0.00");
    }

    // ---- SETTLED ----

    @Test
    @DisplayName("스냅샷이 있으면 마지막 정산 기준으로 세우고, 7일 전 스냅샷이 있으면 순위 변화를 준다")
    void settledRankingUsesSnapshots() {
        User owner = newUser();
        User friend = newUser();
        User newcomer = newUser();
        LeagueCreated created = newLeague(owner);
        leagueService.join(friend.getId(), created.inviteCode());
        League league = leagueRepository.findById(created.leagueId()).orElseThrow();
        LeagueMember ownerMember = memberOf(league.getId(), owner);
        LeagueMember friendMember = memberOf(league.getId(), friend);

        LocalDate asOf = LocalDate.of(2026, 5, 10);
        LocalDate weekAgo = asOf.minusDays(RankingService.RANK_CHANGE_DAYS);
        // 지난주: owner 1위, friend 2위. 이번: friend 1위, owner 2위(지금 LIVE 값은 둘 다 0% 라 스냅샷을 쓰는지 드러난다).
        snapshotRepository.save(new RankSnapshot(league.getId(), owner.getId(), ownerMember.getId(), weekAgo,
                1_010_000, new BigDecimal("1.00"), 1, clock.instant()));
        snapshotRepository.save(new RankSnapshot(league.getId(), friend.getId(), friendMember.getId(), weekAgo,
                1_005_000, new BigDecimal("0.50"), 2, clock.instant()));
        snapshotRepository.save(new RankSnapshot(league.getId(), friend.getId(), friendMember.getId(), asOf,
                1_030_000, new BigDecimal("3.00"), 1, clock.instant()));
        snapshotRepository.save(new RankSnapshot(league.getId(), owner.getId(), ownerMember.getId(), asOf,
                1_020_000, new BigDecimal("2.00"), 2, clock.instant()));

        // 마지막 정산 뒤 들어온 사람: 스냅샷에 없으니 0.00% 로 뒤에 붙는다.
        leagueService.join(newcomer.getId(), created.inviteCode());

        RankingView view = rankingService.ranking(owner.getId(), league.getId());

        assertThat(view.ranking().basis()).isEqualTo(RankBasis.SETTLED);
        assertThat(view.ranking().asOf()).isEqualTo(asOf);
        List<LeagueRanking.Row> rows = view.ranking().rows();
        assertThat(rows).hasSize(3);
        assertThat(rows.get(0).userId()).isEqualTo(friend.getId());
        assertThat(rows.get(0).rank()).isEqualTo(1);
        assertThat(rows.get(0).returnPct()).isEqualByComparingTo("3.00");
        assertThat(rows.get(0).rankChange()).isEqualTo(1);   // 2위 → 1위
        assertThat(rows.get(1).userId()).isEqualTo(owner.getId());
        assertThat(rows.get(1).rank()).isEqualTo(2);
        assertThat(rows.get(1).rankChange()).isEqualTo(-1);  // 1위 → 2위
        assertThat(rows.get(2).userId()).isEqualTo(newcomer.getId());
        assertThat(rows.get(2).rank()).isEqualTo(3);
        assertThat(rows.get(2).returnPct()).isEqualByComparingTo("0.00");
        assertThat(rows.get(2).rankChange()).isNull();
    }

    @Test
    @DisplayName("스냅샷 뒤 탈퇴한 사람은 빠지고 남은 사람의 순위를 1부터 다시 매긴다")
    void settledRankingSkipsWithdrawnAndRenumbers() {
        User owner = newUser();
        User friend = newUser();
        LeagueCreated created = newLeague(owner);
        leagueService.join(friend.getId(), created.inviteCode());
        League league = leagueRepository.findById(created.leagueId()).orElseThrow();
        LocalDate asOf = LocalDate.of(2026, 6, 1);
        snapshotRepository.save(new RankSnapshot(league.getId(), friend.getId(), memberOf(league.getId(), friend).getId(),
                asOf, 1_030_000, new BigDecimal("3.00"), 1, clock.instant()));
        snapshotRepository.save(new RankSnapshot(league.getId(), owner.getId(), memberOf(league.getId(), owner).getId(),
                asOf, 1_020_000, new BigDecimal("2.00"), 2, clock.instant()));
        markWithdrawn(friend);

        List<LeagueRanking.Row> rows = rankingService.ranking(owner.getId(), league.getId()).ranking().rows();

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).userId()).isEqualTo(owner.getId());
        assertThat(rows.get(0).rank()).isEqualTo(1);
        assertThat(rows.get(0).returnPct()).isEqualByComparingTo("2.00");
    }
}
