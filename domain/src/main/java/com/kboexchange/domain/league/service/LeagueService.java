package com.kboexchange.domain.league.service;

import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.domain.AlreadyLeagueMemberException;
import com.kboexchange.domain.league.domain.InviteCodeGenerator;
import com.kboexchange.domain.league.domain.InviteNotFoundException;
import com.kboexchange.domain.league.domain.League;
import com.kboexchange.domain.league.domain.LeagueFullException;
import com.kboexchange.domain.league.domain.LeagueInvite;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.LeagueNotFoundException;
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
import com.kboexchange.domain.user.domain.UserNotFoundException;
import com.kboexchange.domain.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 리그 만들기, 초대, 참여, 조회(docs/api/league.md).
 *
 * <ul>
 *   <li>리그에 들어갈 때 그날(한국 날짜)에 유효한 price_rules.initial_cash 를 받는다. 코드 상수가 아니다.</li>
 *   <li>정원은 리그 행을 잠근 채 확인한다. 같은 리그에 동시에 들어오는 요청은 줄을 선다.</li>
 *   <li>초대 코드로 들어오면 invite_id 를 남기고, 들어온 사람의 invited_by 는 첫 초대만 남긴다.</li>
 * </ul>
 */
@Service
@Transactional
public class LeagueService {

    /** 초대 코드 유일 제약과 겹칠 때 다시 만드는 횟수. 32^8 가지라 실제로 겹치는 일은 거의 없다. */
    private static final int CODE_RETRY = 5;

    private final LeagueRepository leagueRepository;
    private final LeagueMemberRepository memberRepository;
    private final LeagueInviteRepository inviteRepository;
    private final UserRepository userRepository;
    private final PriceRuleService priceRuleService;
    private final LeagueProperties properties;
    private final Clock clock;
    private final InviteCodeGenerator codeGenerator = new InviteCodeGenerator();

    public LeagueService(LeagueRepository leagueRepository,
                         LeagueMemberRepository memberRepository,
                         LeagueInviteRepository inviteRepository,
                         UserRepository userRepository,
                         PriceRuleService priceRuleService,
                         LeagueProperties properties,
                         Clock clock) {
        this.leagueRepository = leagueRepository;
        this.memberRepository = memberRepository;
        this.inviteRepository = inviteRepository;
        this.userRepository = userRepository;
        this.priceRuleService = priceRuleService;
        this.properties = properties;
        this.clock = clock;
    }

    /** 리그를 만든다. 만든 사람은 OWNER 로 들어가 자금을 받고, 첫 초대 행을 함께 만든다. 마지막 본 리그도 이 리그가 된다. */
    public LeagueCreated create(Long userId, String name) {
        User user = requireUser(userId);
        Instant now = clock.instant();

        League league = leagueRepository.save(League.create(name, userId, properties.maxMembers(), now));
        memberRepository.save(LeagueMember.owner(league.getId(), userId, initialCashAt(now), now));
        LeagueInvite invite = newInvite(league.getId(), userId, now);
        user.rememberLastLeague(league.getId());

        return new LeagueCreated(league.getId(), invite.getCode());
    }

    /** 내가 들어간 리그 목록. 들어간 순서. */
    @Transactional(readOnly = true)
    public MyLeaguesView myLeagues(Long userId) {
        User user = requireUser(userId);
        List<LeagueMember> memberships = memberRepository.findByUserIdOrderByJoinedAtAsc(userId);
        Map<Long, League> leagues = leagueRepository
                .findAllById(memberships.stream().map(LeagueMember::getLeagueId).toList())
                .stream()
                .collect(Collectors.toMap(League::getId, Function.identity()));

        List<MyLeaguesView.Summary> summaries = memberships.stream()
                .filter(m -> leagues.containsKey(m.getLeagueId()))
                .map(m -> {
                    League league = leagues.get(m.getLeagueId());
                    return new MyLeaguesView.Summary(league.getId(), league.getName(),
                            memberRepository.countByLeagueId(league.getId()), m.getRole(), m.getJoinedAt());
                })
                .toList();
        return new MyLeaguesView(summaries, user.getLastLeagueId());
    }

    /** 리그 하나와 멤버 목록. 멤버만 볼 수 있다. */
    @Transactional(readOnly = true)
    public LeagueDetailView detail(Long userId, Long leagueId) {
        League league = leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
        LeagueMember me = requireMember(leagueId, userId);

        List<LeagueMember> members = memberRepository.findByLeagueIdOrderByJoinedAtAsc(leagueId);
        Map<Long, User> users = userRepository
                .findAllById(members.stream().map(LeagueMember::getUserId).toList())
                .stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));

        List<LeagueDetailView.Member> memberViews = members.stream()
                .map(m -> new LeagueDetailView.Member(m.getUserId(),
                        Optional.ofNullable(users.get(m.getUserId())).map(User::getNickname).orElse(null),
                        m.getRole(), m.getJoinedAt()))
                .toList();
        return new LeagueDetailView(league.getId(), league.getName(), members.size(), league.getMaxMembers(),
                me.getRole(), memberViews);
    }

    /** 초대 행을 하나 더 만든다. 공유 버튼을 누른 횟수가 행 수다. 멤버만 만들 수 있다. */
    public InviteCreated createInvite(Long userId, Long leagueId) {
        leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
        requireMember(leagueId, userId);
        LeagueInvite invite = newInvite(leagueId, userId, clock.instant());
        return new InviteCreated(invite.getId(), invite.getCode());
    }

    /**
     * 초대 코드 미리보기. 로그인하지 않은 사람도 볼 수 있다.
     *
     * @param viewerUserId 보는 사람. 로그인하지 않았으면 empty
     */
    @Transactional(readOnly = true)
    public InvitePreviewView preview(String code, Optional<Long> viewerUserId) {
        LeagueInvite invite = requireInvite(code);
        League league = leagueRepository.findById(invite.getLeagueId())
                .orElseThrow(() -> new InviteNotFoundException(code));
        long memberCount = memberRepository.countByLeagueId(league.getId());
        String inviterNickname = userRepository.findById(invite.getInviterUserId()).map(User::getNickname).orElse(null);
        boolean alreadyMember = viewerUserId
                .map(id -> memberRepository.existsByLeagueIdAndUserId(league.getId(), id))
                .orElse(false);
        return new InvitePreviewView(league.getName(), memberCount, league.getMaxMembers(),
                league.isFull(memberCount), inviterNickname, alreadyMember);
    }

    /**
     * 초대 코드로 리그에 들어간다. 자금을 받고, invite_id 를 남기고, 마지막 본 리그를 이 리그로 바꾼다.
     *
     * @return 들어간 리그 ID
     * @throws InviteNotFoundException      없는 코드
     * @throws AlreadyLeagueMemberException 이미 멤버
     * @throws LeagueFullException          정원 초과
     */
    public Long join(Long userId, String code) {
        User user = requireUser(userId);
        LeagueInvite invite = requireInvite(code);

        // 정원 확인과 멤버 추가 사이에 다른 참여가 끼어들지 못하게 리그 행을 잠근다.
        League league = leagueRepository.findByIdForUpdate(invite.getLeagueId())
                .orElseThrow(() -> new InviteNotFoundException(code));
        if (memberRepository.existsByLeagueIdAndUserId(league.getId(), userId)) {
            throw new AlreadyLeagueMemberException(league.getId(), userId);
        }
        long memberCount = memberRepository.countByLeagueId(league.getId());
        if (league.isFull(memberCount)) {
            throw new LeagueFullException(league.getId(), league.getMaxMembers());
        }

        Instant now = clock.instant();
        memberRepository.save(LeagueMember.invited(league.getId(), userId, invite.getId(), initialCashAt(now), now));
        user.rememberInvitedBy(invite.getInviterUserId());
        user.rememberLastLeague(league.getId());
        return league.getId();
    }

    /** 마지막으로 본 리그를 바꾼다(HOME-01 ①). 멤버가 아닌 리그는 거절한다. */
    public void rememberLastLeague(Long userId, Long leagueId) {
        User user = requireUser(userId);
        leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
        requireMember(leagueId, userId);
        user.rememberLastLeague(leagueId);
    }

    // ---- 내부 ----

    /** 그 시각의 한국 날짜에 유효한 시작 자금. */
    private long initialCashAt(Instant now) {
        return priceRuleService.ruleFor(KoreaTime.dateOf(now)).getInitialCash();
    }

    private LeagueInvite newInvite(Long leagueId, Long inviterUserId, Instant now) {
        for (int attempt = 0; attempt < CODE_RETRY; attempt++) {
            String code = codeGenerator.next();
            if (!inviteRepository.existsByCode(code)) {
                return inviteRepository.save(new LeagueInvite(leagueId, inviterUserId, code, now));
            }
        }
        throw new IllegalStateException("초대 코드를 " + CODE_RETRY + "번 만들었지만 모두 겹쳤습니다");
    }

    private User requireUser(Long userId) {
        return userRepository.findById(userId).orElseThrow(() -> new UserNotFoundException(userId));
    }

    private LeagueMember requireMember(Long leagueId, Long userId) {
        return memberRepository.findByLeagueIdAndUserId(leagueId, userId)
                .orElseThrow(() -> new NotLeagueMemberException(leagueId, userId));
    }

    private LeagueInvite requireInvite(String rawCode) {
        if (!InviteCodeGenerator.looksLikeCode(rawCode)) {
            throw new InviteNotFoundException(rawCode);
        }
        return inviteRepository.findByCode(rawCode.toUpperCase())
                .orElseThrow(() -> new InviteNotFoundException(rawCode));
    }
}
