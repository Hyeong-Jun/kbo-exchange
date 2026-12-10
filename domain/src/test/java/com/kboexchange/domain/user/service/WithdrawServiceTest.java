package com.kboexchange.domain.user.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.league.domain.League;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.LeagueRole;
import com.kboexchange.domain.league.dto.LeagueCreated;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.league.service.LeagueService;
import com.kboexchange.domain.order.domain.OrderSide;
import com.kboexchange.domain.order.dto.PlaceOrderCommand;
import com.kboexchange.domain.order.service.OrderService;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.domain.UserNotFoundException;
import com.kboexchange.domain.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 탈퇴 즉시 처리(docs/screens.md MY-01 ④, docs/api/home.md '탈퇴 처리 · 즉시')를 실제 DDL 위에서 확인한다. */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class WithdrawServiceTest {

    @Autowired
    private WithdrawService withdrawService;
    @Autowired
    private LeagueService leagueService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private LeagueRepository leagueRepository;
    @Autowired
    private LeagueMemberRepository memberRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;

    private final List<Long> userIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Long id : userIds) {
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

    private User reload(User user) {
        return userRepository.findById(user.getId()).orElseThrow();
    }

    private LeagueMember memberOf(Long leagueId, User user) {
        return memberRepository.findByLeagueIdAndUserId(leagueId, user.getId()).orElseThrow();
    }

    @Test
    @DisplayName("탈퇴하면 withdrawn_at 이 찍히고, 다시 눌러도 처음 시각이 유지되며 false 를 돌려준다(멱등)")
    void marksWithdrawnOnce() {
        User user = newUser();
        Instant first = clock.instant();

        assertThat(withdrawService.withdraw(user.getId(), first)).isTrue();
        assertThat(reload(user).getWithdrawnAt()).isEqualTo(first.truncatedTo(java.time.temporal.ChronoUnit.MICROS));

        assertThat(withdrawService.withdraw(user.getId(), first.plus(Duration.ofHours(1)))).isFalse();
        assertThat(reload(user).getWithdrawnAt()).isEqualTo(first.truncatedTo(java.time.temporal.ChronoUnit.MICROS));
    }

    @Test
    @DisplayName("없는 사용자는 예외")
    void unknownUser() {
        assertThatThrownBy(() -> withdrawService.withdraw(-1L, clock.instant()))
                .isInstanceOf(UserNotFoundException.class);
    }

    @Test
    @DisplayName("다른 사람의 invited_by 에서 탈퇴한 사람을 지운다")
    void clearsInvitedByOfOthers() {
        User inviter = newUser();
        User invitee = newUser();
        LeagueCreated created = leagueService.create(inviter.getId(), "초대 리그");
        leagueService.join(invitee.getId(), created.inviteCode());
        assertThat(reload(invitee).getInvitedBy()).isEqualTo(inviter.getId());

        withdrawService.withdraw(inviter.getId(), clock.instant());

        assertThat(reload(invitee).getInvitedBy()).isNull();
    }

    @Test
    @DisplayName("리그장이 탈퇴하면 가장 오래된 멤버가 리그장이 되고 리그는 그대로 이어진다")
    void handsOverLeagueToOldestMember() {
        User owner = newUser();
        User second = newUser();
        User third = newUser();
        LeagueCreated created = leagueService.create(owner.getId(), "이전 리그");
        leagueService.join(second.getId(), created.inviteCode());
        leagueService.join(third.getId(), created.inviteCode());
        orderService.place(new PlaceOrderCommand(second.getId(), created.leagueId(), 1L, OrderSide.BUY, 3,
                UUID.randomUUID().toString(), null));

        withdrawService.withdraw(owner.getId(), clock.instant());

        League league = leagueRepository.findById(created.leagueId()).orElseThrow();
        assertThat(league.getOwnerUserId()).isEqualTo(second.getId());
        assertThat(memberOf(league.getId(), second).getRole()).isEqualTo(LeagueRole.OWNER);
        assertThat(memberOf(league.getId(), third).getRole()).isEqualTo(LeagueRole.MEMBER);
        assertThat(memberOf(league.getId(), owner).getRole()).isEqualTo(LeagueRole.MEMBER);
        // 다음 날 배치가 지우기 전까지 떠난 사람의 멤버 행과 보유는 남아 있다.
        assertThat(memberRepository.countByLeagueId(league.getId())).isEqualTo(3);
        assertThat(memberOf(league.getId(), second).getCash()).isEqualTo(970_000L);
    }

    @Test
    @DisplayName("탈퇴한 멤버는 리그장을 넘겨받지 못한다")
    void skipsWithdrawnSuccessors() {
        User owner = newUser();
        User gone = newUser();
        User active = newUser();
        LeagueCreated created = leagueService.create(owner.getId(), "승계 리그");
        leagueService.join(gone.getId(), created.inviteCode());
        leagueService.join(active.getId(), created.inviteCode());
        withdrawService.withdraw(gone.getId(), clock.instant());

        withdrawService.withdraw(owner.getId(), clock.instant());

        assertThat(leagueRepository.findById(created.leagueId()).orElseThrow().getOwnerUserId()).isEqualTo(active.getId());
        assertThat(memberOf(created.leagueId(), active).getRole()).isEqualTo(LeagueRole.OWNER);
    }

    @Test
    @DisplayName("혼자 남은 리그는 지워지고(멤버·초대·보유·주문도 함께) 마지막 본 리그도 비운다")
    void deletesLeagueWhenAlone() {
        User owner = newUser();
        LeagueCreated created = leagueService.create(owner.getId(), "혼자 리그");
        orderService.place(new PlaceOrderCommand(owner.getId(), created.leagueId(), 1L, OrderSide.BUY, 2,
                UUID.randomUUID().toString(), null));
        assertThat(reload(owner).getLastLeagueId()).isEqualTo(created.leagueId());

        withdrawService.withdraw(owner.getId(), clock.instant());

        assertThat(leagueRepository.findById(created.leagueId())).isEmpty();
        assertThat(count("tb_league_members", "league_id", created.leagueId())).isZero();
        assertThat(count("tb_league_invites", "league_id", created.leagueId())).isZero();
        assertThat(count("tb_orders", "league_id", created.leagueId())).isZero();
        assertThat(reload(owner).getLastLeagueId()).isNull();
        assertThat(reload(owner).isWithdrawn()).isTrue();
    }

    @Test
    @DisplayName("일반 멤버가 탈퇴하면 리그와 리그장은 그대로다")
    void memberWithdrawalKeepsLeague() {
        User owner = newUser();
        User member = newUser();
        LeagueCreated created = leagueService.create(owner.getId(), "유지 리그");
        leagueService.join(member.getId(), created.inviteCode());

        withdrawService.withdraw(member.getId(), clock.instant());

        assertThat(leagueRepository.findById(created.leagueId()).orElseThrow().getOwnerUserId()).isEqualTo(owner.getId());
        assertThat(reload(member).isWithdrawn()).isTrue();
    }

    private long count(String table, String column, Long value) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table + " WHERE " + column + " = :v").param("v", value)
                .query(Long.class).single();
    }
}
