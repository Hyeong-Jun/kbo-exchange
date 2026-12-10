package com.kboexchange.domain.league.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.domain.AlreadyLeagueMemberException;
import com.kboexchange.domain.league.domain.InvalidLeagueNameException;
import com.kboexchange.domain.league.domain.InviteNotFoundException;
import com.kboexchange.domain.league.domain.League;
import com.kboexchange.domain.league.domain.LeagueFullException;
import com.kboexchange.domain.league.domain.LeagueInvite;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.LeagueRole;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import com.kboexchange.domain.league.dto.InviteCreated;
import com.kboexchange.domain.league.dto.InvitePreviewView;
import com.kboexchange.domain.league.dto.LeagueCreated;
import com.kboexchange.domain.league.dto.LeagueDetailView;
import com.kboexchange.domain.league.dto.MyLeaguesView;
import com.kboexchange.domain.league.repository.LeagueInviteRepository;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.market.service.PriceRuleService;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 리그 규칙(docs/api/league.md)을 실제 DDL 위에서 확인한다.
 * 시작 자금은 상수가 아니라 그날 유효한 tb_price_rules 행에서 와야 한다.
 */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
class LeagueServiceTest {

    @Autowired
    private LeagueService leagueService;
    @Autowired
    private LeagueRepository leagueRepository;
    @Autowired
    private LeagueMemberRepository memberRepository;
    @Autowired
    private LeagueInviteRepository inviteRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PriceRuleService priceRuleService;
    @Autowired
    private Clock clock;

    private User newUser() {
        return userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
    }

    private long expectedInitialCash() {
        return priceRuleService.ruleFor(KoreaTime.dateOf(clock.instant())).getInitialCash();
    }

    // ---- 만들기 ----

    @Test
    @DisplayName("리그를 만들면 OWNER 멤버, 그날 price_rules 의 시작 자금, 첫 초대 행이 생기고 마지막 본 리그가 된다")
    void createMakesOwnerMemberWithInitialCashAndFirstInvite() {
        User owner = newUser();

        LeagueCreated created = leagueService.create(owner.getId(), "  우리 동네 야구단 ");

        League league = leagueRepository.findById(created.leagueId()).orElseThrow();
        assertThat(league.getName()).isEqualTo("우리 동네 야구단");
        assertThat(league.getOwnerUserId()).isEqualTo(owner.getId());
        assertThat(league.getMaxMembers()).isEqualTo(20);

        LeagueMember member = memberRepository.findByLeagueIdAndUserId(league.getId(), owner.getId()).orElseThrow();
        assertThat(member.getRole()).isEqualTo(LeagueRole.OWNER);
        assertThat(member.getInviteId()).isNull();
        assertThat(member.getInitialCash()).isEqualTo(expectedInitialCash()).isEqualTo(1_000_000L);
        assertThat(member.getCash()).isEqualTo(member.getInitialCash());

        LeagueInvite invite = inviteRepository.findByCode(created.inviteCode()).orElseThrow();
        assertThat(invite.getLeagueId()).isEqualTo(league.getId());
        assertThat(invite.getInviterUserId()).isEqualTo(owner.getId());
        assertThat(created.inviteCode()).matches("[A-HJ-NP-Z2-9]{8}");

        assertThat(userRepository.findById(owner.getId()).orElseThrow().getLastLeagueId()).isEqualTo(league.getId());
    }

    @Test
    @DisplayName("리그 이름이 비었거나 2~20자가 아니면 거절하고 아무 행도 만들지 않는다")
    void createRejectsBadName() {
        User owner = newUser();
        long leaguesBefore = leagueRepository.count();

        assertThatThrownBy(() -> leagueService.create(owner.getId(), " "))
                .isInstanceOf(InvalidLeagueNameException.class);
        assertThatThrownBy(() -> leagueService.create(owner.getId(), "가"))
                .isInstanceOf(InvalidLeagueNameException.class);
        assertThatThrownBy(() -> leagueService.create(owner.getId(), "가".repeat(21)))
                .isInstanceOf(InvalidLeagueNameException.class);

        assertThat(leagueRepository.count()).isEqualTo(leaguesBefore);
        assertThat(memberRepository.findByUserIdOrderByJoinedAtAsc(owner.getId())).isEmpty();
    }

    // ---- 참여 ----

    @Test
    @DisplayName("초대 코드로 들어오면 MEMBER, invite_id, 시작 자금, invited_by, 마지막 본 리그가 기록된다")
    void joinRecordsInviteAndInvitedBy() {
        User owner = newUser();
        User friend = newUser();
        LeagueCreated created = leagueService.create(owner.getId(), "친구 리그");
        LeagueInvite invite = inviteRepository.findByCode(created.inviteCode()).orElseThrow();

        Long leagueId = leagueService.join(friend.getId(), created.inviteCode());

        assertThat(leagueId).isEqualTo(created.leagueId());
        LeagueMember member = memberRepository.findByLeagueIdAndUserId(leagueId, friend.getId()).orElseThrow();
        assertThat(member.getRole()).isEqualTo(LeagueRole.MEMBER);
        assertThat(member.getInviteId()).isEqualTo(invite.getId());
        assertThat(member.getInitialCash()).isEqualTo(expectedInitialCash());
        assertThat(member.getCash()).isEqualTo(expectedInitialCash());

        User reloaded = userRepository.findById(friend.getId()).orElseThrow();
        assertThat(reloaded.getInvitedBy()).isEqualTo(owner.getId());
        assertThat(reloaded.getLastLeagueId()).isEqualTo(leagueId);
        assertThat(memberRepository.countByLeagueId(leagueId)).isEqualTo(2);
    }

    @Test
    @DisplayName("소문자로 넣은 코드도 같은 초대로 본다")
    void joinAcceptsLowercaseCode() {
        User owner = newUser();
        User friend = newUser();
        LeagueCreated created = leagueService.create(owner.getId(), "친구 리그");

        Long leagueId = leagueService.join(friend.getId(), created.inviteCode().toLowerCase());

        assertThat(leagueId).isEqualTo(created.leagueId());
    }

    @Test
    @DisplayName("invited_by 는 첫 초대만 남긴다. 다른 리그에 다른 사람 초대로 들어가도 바뀌지 않는다")
    void invitedByIsSetOnlyOnce() {
        User a = newUser();
        User b = newUser();
        User newcomer = newUser();
        LeagueCreated leagueA = leagueService.create(a.getId(), "A의 리그");
        LeagueCreated leagueB = leagueService.create(b.getId(), "B의 리그");

        leagueService.join(newcomer.getId(), leagueA.inviteCode());
        leagueService.join(newcomer.getId(), leagueB.inviteCode());

        User reloaded = userRepository.findById(newcomer.getId()).orElseThrow();
        assertThat(reloaded.getInvitedBy()).isEqualTo(a.getId());
        assertThat(reloaded.getLastLeagueId()).isEqualTo(leagueB.leagueId());
    }

    @Test
    @DisplayName("이미 멤버면(리그장 자신 포함) 거절하고 리그 ID를 알려 준다")
    void joinRejectsExistingMember() {
        User owner = newUser();
        User friend = newUser();
        LeagueCreated created = leagueService.create(owner.getId(), "친구 리그");
        leagueService.join(friend.getId(), created.inviteCode());

        assertThatThrownBy(() -> leagueService.join(friend.getId(), created.inviteCode()))
                .isInstanceOf(AlreadyLeagueMemberException.class)
                .satisfies(e -> assertThat(((AlreadyLeagueMemberException) e).getLeagueId()).isEqualTo(created.leagueId()));
        assertThatThrownBy(() -> leagueService.join(owner.getId(), created.inviteCode()))
                .isInstanceOf(AlreadyLeagueMemberException.class);

        assertThat(memberRepository.countByLeagueId(created.leagueId())).isEqualTo(2);
    }

    @Test
    @DisplayName("정원에 닿은 리그는 참여를 거절한다")
    void joinRejectsWhenFull() {
        User owner = newUser();
        User second = newUser();
        User third = newUser();
        Instant now = clock.instant();
        League small = leagueRepository.save(League.create("둘만 리그", owner.getId(), 2, now));
        memberRepository.save(LeagueMember.owner(small.getId(), owner.getId(), expectedInitialCash(), now));
        InviteCreated invite = leagueService.createInvite(owner.getId(), small.getId());

        leagueService.join(second.getId(), invite.inviteCode());

        assertThatThrownBy(() -> leagueService.join(third.getId(), invite.inviteCode()))
                .isInstanceOf(LeagueFullException.class);
        assertThat(memberRepository.countByLeagueId(small.getId())).isEqualTo(2);
        assertThat(memberRepository.existsByLeagueIdAndUserId(small.getId(), third.getId())).isFalse();
    }

    @Test
    @DisplayName("없는 코드나 코드 모양이 아닌 값은 INVITE_NOT_FOUND")
    void joinRejectsUnknownCode() {
        User user = newUser();

        assertThatThrownBy(() -> leagueService.join(user.getId(), "ZZZZZZZZ"))
                .isInstanceOf(InviteNotFoundException.class);
        assertThatThrownBy(() -> leagueService.join(user.getId(), "not-a-code"))
                .isInstanceOf(InviteNotFoundException.class);
        assertThatThrownBy(() -> leagueService.preview("A", Optional.empty()))
                .isInstanceOf(InviteNotFoundException.class);
    }

    // ---- 초대 ----

    @Test
    @DisplayName("친구 초대를 누를 때마다 초대 행이 하나씩 늘고, 멤버가 아니면 만들 수 없다")
    void createInviteAddsRowPerShare() {
        User owner = newUser();
        User stranger = newUser();
        LeagueCreated created = leagueService.create(owner.getId(), "친구 리그");
        long before = inviteRepository.count();

        InviteCreated first = leagueService.createInvite(owner.getId(), created.leagueId());
        InviteCreated second = leagueService.createInvite(owner.getId(), created.leagueId());

        assertThat(inviteRepository.count()).isEqualTo(before + 2);
        assertThat(first.inviteCode()).isNotEqualTo(second.inviteCode());
        assertThatThrownBy(() -> leagueService.createInvite(stranger.getId(), created.leagueId()))
                .isInstanceOf(NotLeagueMemberException.class);
    }

    @Test
    @DisplayName("초대 미리보기: 비로그인은 alreadyMember=false, 멤버는 true, 가득 차면 full=true")
    void previewShowsLeagueAndMembership() {
        User owner = newUser();
        User friend = newUser();
        Instant now = clock.instant();
        League small = leagueRepository.save(League.create("둘만 리그", owner.getId(), 2, now));
        memberRepository.save(LeagueMember.owner(small.getId(), owner.getId(), expectedInitialCash(), now));
        String code = leagueService.createInvite(owner.getId(), small.getId()).inviteCode();

        InvitePreviewView anonymous = leagueService.preview(code, Optional.empty());
        assertThat(anonymous.leagueName()).isEqualTo("둘만 리그");
        assertThat(anonymous.memberCount()).isEqualTo(1);
        assertThat(anonymous.maxMembers()).isEqualTo(2);
        assertThat(anonymous.full()).isFalse();
        assertThat(anonymous.alreadyMember()).isFalse();
        assertThat(anonymous.inviterNickname()).isNull();

        assertThat(leagueService.preview(code, Optional.of(owner.getId())).alreadyMember()).isTrue();

        leagueService.join(friend.getId(), code);
        InvitePreviewView afterFull = leagueService.preview(code, Optional.empty());
        assertThat(afterFull.full()).isTrue();
        assertThat(afterFull.memberCount()).isEqualTo(2);
    }

    // ---- 조회 ----

    @Test
    @DisplayName("내 리그 목록은 들어간 순서이고 멤버 수와 역할, 마지막 본 리그를 함께 준다")
    void myLeaguesInJoinOrder() {
        User owner = newUser();
        User friend = newUser();
        LeagueCreated first = leagueService.create(friend.getId(), "친구가 만든 리그");
        LeagueCreated mine = leagueService.create(owner.getId(), "내가 만든 리그");
        leagueService.join(owner.getId(), first.inviteCode());

        MyLeaguesView view = leagueService.myLeagues(owner.getId());

        assertThat(view.leagues()).extracting(MyLeaguesView.Summary::leagueId)
                .containsExactly(mine.leagueId(), first.leagueId());
        assertThat(view.leagues().get(0).myRole()).isEqualTo(LeagueRole.OWNER);
        assertThat(view.leagues().get(0).memberCount()).isEqualTo(1);
        assertThat(view.leagues().get(1).myRole()).isEqualTo(LeagueRole.MEMBER);
        assertThat(view.leagues().get(1).memberCount()).isEqualTo(2);
        assertThat(view.lastLeagueId()).isEqualTo(first.leagueId());

        assertThat(leagueService.myLeagues(newUser().getId()).leagues()).isEmpty();
    }

    @Test
    @DisplayName("리그 상세는 멤버에게만 보이고 멤버 목록에 금액은 없다")
    void detailOnlyForMembers() {
        User owner = newUser();
        User friend = newUser();
        User stranger = newUser();
        LeagueCreated created = leagueService.create(owner.getId(), "친구 리그");
        leagueService.join(friend.getId(), created.inviteCode());

        LeagueDetailView detail = leagueService.detail(friend.getId(), created.leagueId());

        assertThat(detail.name()).isEqualTo("친구 리그");
        assertThat(detail.memberCount()).isEqualTo(2);
        assertThat(detail.maxMembers()).isEqualTo(20);
        assertThat(detail.myRole()).isEqualTo(LeagueRole.MEMBER);
        assertThat(detail.members()).extracting(LeagueDetailView.Member::userId)
                .containsExactly(owner.getId(), friend.getId());
        assertThat(detail.members().get(0).role()).isEqualTo(LeagueRole.OWNER);

        assertThatThrownBy(() -> leagueService.detail(stranger.getId(), created.leagueId()))
                .isInstanceOf(NotLeagueMemberException.class);
    }

    @Test
    @DisplayName("마지막 본 리그는 멤버인 리그로만 바꿀 수 있다")
    void rememberLastLeagueRequiresMembership() {
        User owner = newUser();
        User stranger = newUser();
        LeagueCreated a = leagueService.create(owner.getId(), "A 리그");
        LeagueCreated b = leagueService.create(owner.getId(), "B 리그");
        assertThat(userRepository.findById(owner.getId()).orElseThrow().getLastLeagueId()).isEqualTo(b.leagueId());

        leagueService.rememberLastLeague(owner.getId(), a.leagueId());
        assertThat(userRepository.findById(owner.getId()).orElseThrow().getLastLeagueId()).isEqualTo(a.leagueId());

        assertThatThrownBy(() -> leagueService.rememberLastLeague(stranger.getId(), a.leagueId()))
                .isInstanceOf(NotLeagueMemberException.class);
        assertThat(userRepository.findById(stranger.getId()).orElseThrow().getLastLeagueId()).isNull();
    }
}
