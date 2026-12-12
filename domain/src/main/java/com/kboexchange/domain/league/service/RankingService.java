package com.kboexchange.domain.league.service;

import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.domain.League;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.domain.LeagueNotFoundException;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import com.kboexchange.domain.league.domain.RankBasis;
import com.kboexchange.domain.league.domain.RankSnapshot;
import com.kboexchange.domain.league.dto.LeagueRanking;
import com.kboexchange.domain.league.dto.RankingView;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.league.repository.RankSnapshotRepository;
import com.kboexchange.domain.market.domain.TeamPrice;
import com.kboexchange.domain.market.repository.TeamPriceRepository;
import com.kboexchange.domain.order.domain.Holding;
import com.kboexchange.domain.order.repository.HoldingRepository;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 리그 순위(docs/screens.md LEG-01, docs/api/home.md '순위 응답').
 *
 * <ul>
 *   <li>기준은 '마지막 정산 기준 시즌 수익률'. 정산 배치가 쓴 올해(KST) 스냅샷(tb_rank_snapshots)이 있으면 그 날짜 것을 쓰고
 *       (SETTLED), 아직 없으면 지금 현금·보유·기준가로 계산한다(LIVE). 지난해 스냅샷은 보지 않는다. 1월 1일 시즌 초기화 뒤
 *       지난 시즌 순위가 새 시즌 순위로 보이지 않게 하기 위해서다.</li>
 *   <li>정렬: 수익률 내림차순, 동률이면 먼저 들어온 사람(joined_at 오름차순). 설계의 '먼저 도달한 사람'은 도달 시각 기록이
 *       없어 6단계에서는 이렇게 둔다(결정 필요).</li>
 *   <li>탈퇴한 멤버(withdrawn_at NOT NULL)는 즉시 빠진다(MY-01 ④).</li>
 *   <li>마지막 정산 뒤 들어온 멤버는 스냅샷에 없다. 기준가는 정산 때만 바뀌므로 그 사람의 수익률은 정확히 0.00% 다.
 *       스냅샷 행 뒤에 들어온 순서로 붙인다.</li>
 *   <li>홈 총자산 카드의 순위도 이 서비스에서 나온다. 두 화면의 순위가 항상 같아야 한다(LEG-01 완료 기준).</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class RankingService {

    /** 지난주 대비 순위 변화를 볼 때 비교하는 스냅샷의 날짜 차이. */
    public static final int RANK_CHANGE_DAYS = 7;

    private final LeagueRepository leagueRepository;
    private final LeagueMemberRepository memberRepository;
    private final RankSnapshotRepository snapshotRepository;
    private final HoldingRepository holdingRepository;
    private final TeamPriceRepository priceRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public RankingService(LeagueRepository leagueRepository,
                          LeagueMemberRepository memberRepository,
                          RankSnapshotRepository snapshotRepository,
                          HoldingRepository holdingRepository,
                          TeamPriceRepository priceRepository,
                          UserRepository userRepository,
                          Clock clock) {
        this.leagueRepository = leagueRepository;
        this.memberRepository = memberRepository;
        this.snapshotRepository = snapshotRepository;
        this.holdingRepository = holdingRepository;
        this.priceRepository = priceRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    /** GET /api/leagues/{leagueId}/ranking. 멤버만 볼 수 있다. */
    public RankingView ranking(Long userId, Long leagueId) {
        League league = leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
        memberRepository.findByLeagueIdAndUserId(leagueId, userId)
                .orElseThrow(() -> new NotLeagueMemberException(leagueId, userId));

        List<ActiveMember> members = activeMembers(leagueId);
        LeagueRanking ranking = rank(league, members);
        return new RankingView(clock.instant(),
                new RankingView.LeagueInfo(league.getId(), league.getName(), members.size(), league.getMaxMembers()),
                ranking, userId);
    }

    /** 리그 순위표. 홈 서비스가 내 순위를 찾을 때도 이걸 부른다. 멤버 확인은 부르는 쪽이 한다. */
    public LeagueRanking rankingOf(League league) {
        return rank(league, activeMembers(league.getId()));
    }

    /** 탈퇴하지 않은 멤버 수. 홈·순위 응답의 memberCount. */
    public long activeMemberCount(Long leagueId) {
        return activeMembers(leagueId).size();
    }

    /**
     * 총자산과 시즌 수익률. 홈 총자산 카드가 쓴다.
     *
     * @return (총자산, 보유 평가액, 수익률)
     */
    public Valuation valuationOf(LeagueMember member) {
        Map<Long, Long> prices = latestPrices();
        long holdingsValue = holdingsValue(holdingRepository.findByLeagueMemberId(member.getId()), prices);
        long total = member.getCash() + holdingsValue;
        return new Valuation(total, holdingsValue, returnPct(total, member.getInitialCash()));
    }

    /** 총자산(P), 보유 평가액(P), 시즌 수익률(%). */
    public record Valuation(long totalAssets, long holdingsValue, BigDecimal returnPct) {
    }

    /**
     * 지금 값으로 계산한 한 사람의 순위. 정산 뒤 순위 스냅샷(tb_rank_snapshots)을 쓸 때 쓴다.
     *
     * @param rank 1부터. 정렬은 LIVE 순위와 같다
     */
    public record LiveScore(int rank, LeagueMember member, long totalAssets, BigDecimal returnPct) {
    }

    /** 리그의 지금 순위(탈퇴한 멤버 제외). 순위 스냅샷이 이 값을 그대로 저장한다. */
    public List<LiveScore> liveScores(Long leagueId) {
        return score(activeMembers(leagueId)).stream()
                .map(s -> new LiveScore(s.rank(), s.am().member(), s.totalAssets(), s.returnPct()))
                .toList();
    }

    /** 시즌 수익률 = (총자산 ÷ 시작 자금 − 1) × 100, 소수 둘째 자리 반올림(HALF_UP). 시작 자금이 0이면 0. */
    public static BigDecimal returnPct(long totalAssets, long initialCash) {
        if (initialCash <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(totalAssets - initialCash)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(initialCash), 2, RoundingMode.HALF_UP);
    }

    // ---- 내부 ----

    /** 멤버와 사용자 행을 함께 들고 다닌다. 탈퇴한 사람은 뺀다. */
    private record ActiveMember(LeagueMember member, User user) {
    }

    private List<ActiveMember> activeMembers(Long leagueId) {
        List<LeagueMember> members = memberRepository.findByLeagueIdOrderByJoinedAtAsc(leagueId);
        Map<Long, User> users = userRepository
                .findAllById(members.stream().map(LeagueMember::getUserId).toList())
                .stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        return members.stream()
                .filter(m -> users.containsKey(m.getUserId()) && !users.get(m.getUserId()).isWithdrawn())
                .map(m -> new ActiveMember(m, users.get(m.getUserId())))
                .toList();
    }

    private LeagueRanking rank(League league, List<ActiveMember> members) {
        LocalDate seasonStart = KoreaTime.dateOf(clock.instant()).withDayOfYear(1);
        Optional<LocalDate> latest = snapshotRepository.findLatestDateSince(league.getId(), seasonStart);
        return latest.map(date -> settled(league, members, date, seasonStart)).orElseGet(() -> live(members));
    }

    /** 지금 값으로 매긴 한 사람. */
    private record Scored(int rank, ActiveMember am, long totalAssets, BigDecimal returnPct) {
    }

    /** 지금 현금·보유·기준가로 수익률을 계산해 순위를 매긴다. 수익률 내림차순, 동률이면 먼저 들어온 사람. */
    private List<Scored> score(List<ActiveMember> members) {
        Map<Long, Long> prices = latestPrices();
        Map<Long, List<Holding>> holdingsByMember = members.isEmpty() ? Map.of() : holdingRepository
                .findByLeagueMemberIdIn(members.stream().map(am -> am.member().getId()).toList())
                .stream()
                .collect(Collectors.groupingBy(Holding::getLeagueMemberId));

        List<Scored> scored = new ArrayList<>();
        for (ActiveMember am : members) {
            long total = am.member().getCash()
                    + holdingsValue(holdingsByMember.getOrDefault(am.member().getId(), List.of()), prices);
            scored.add(new Scored(0, am, total, returnPct(total, am.member().getInitialCash())));
        }
        scored.sort(Comparator.comparing(Scored::returnPct).reversed()
                .thenComparing(s -> s.am().member().getJoinedAt())
                .thenComparing(s -> s.am().member().getUserId()));

        List<Scored> ranked = new ArrayList<>();
        for (int i = 0; i < scored.size(); i++) {
            Scored s = scored.get(i);
            ranked.add(new Scored(i + 1, s.am(), s.totalAssets(), s.returnPct()));
        }
        return ranked;
    }

    /** 올해 스냅샷이 없을 때: 지금 값으로 계산. */
    private LeagueRanking live(List<ActiveMember> members) {
        List<LeagueRanking.Row> rows = score(members).stream()
                .map(s -> new LeagueRanking.Row(s.rank(), s.am().user().getId(), s.am().user().getNickname(),
                        s.returnPct(), null, s.am().member().getJoinedAt()))
                .toList();
        return new LeagueRanking(RankBasis.LIVE, null, rows);
    }

    /**
     * 스냅샷이 있을 때: 그 날짜의 행을 순위 순으로. 7일 전 스냅샷이 있으면 순위 변화도 함께.
     * 7일 전이 지난해면(시즌 초기화 전 시즌) 비교하지 않는다.
     */
    private LeagueRanking settled(League league, List<ActiveMember> members, LocalDate asOf, LocalDate seasonStart) {
        Map<Long, ActiveMember> byUser = members.stream()
                .collect(Collectors.toMap(am -> am.user().getId(), Function.identity()));
        LocalDate previousDate = asOf.minusDays(RANK_CHANGE_DAYS);
        Map<Long, Integer> previousRank = previousDate.isBefore(seasonStart) ? Map.of() : snapshotRepository
                .findByLeagueIdAndKstDateOrderByRankNoAsc(league.getId(), previousDate)
                .stream()
                .collect(Collectors.toMap(RankSnapshot::getUserId, RankSnapshot::getRankNo, (a, b) -> a));

        List<LeagueRanking.Row> rows = new ArrayList<>();
        Map<Long, Boolean> placed = new HashMap<>();
        for (RankSnapshot s : snapshotRepository.findByLeagueIdAndKstDateOrderByRankNoAsc(league.getId(), asOf)) {
            ActiveMember am = byUser.get(s.getUserId());
            if (am == null) {
                continue; // 스냅샷 뒤 탈퇴한 사람은 빼고, 아래서 순위를 다시 매긴다.
            }
            Integer prev = previousRank.get(s.getUserId());
            Integer change = prev == null ? null : prev - s.getRankNo();
            rows.add(new LeagueRanking.Row(s.getRankNo(), am.user().getId(), am.user().getNickname(), s.getReturnPct(),
                    change, am.member().getJoinedAt()));
            placed.put(s.getUserId(), true);
        }
        // 마지막 정산 뒤 들어온 멤버: 기준가가 그대로이므로 수익률 0.00%. 들어온 순서로 뒤에 붙인다.
        for (ActiveMember am : members) {
            if (!placed.containsKey(am.user().getId())) {
                rows.add(new LeagueRanking.Row(0, am.user().getId(), am.user().getNickname(),
                        BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP), null, am.member().getJoinedAt()));
            }
        }
        // 탈퇴자가 빠졌거나 새 멤버가 붙었으면 1부터 다시 번호를 매긴다. 상대 순서는 그대로다.
        List<LeagueRanking.Row> renumbered = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            LeagueRanking.Row r = rows.get(i);
            renumbered.add(new LeagueRanking.Row(i + 1, r.userId(), r.nickname(), r.returnPct(), r.rankChange(),
                    r.joinedAt()));
        }
        return new LeagueRanking(RankBasis.SETTLED, asOf, renumbered);
    }

    /** teamId → 지금 기준가. */
    private Map<Long, Long> latestPrices() {
        return priceRepository.findLatestPerTeam().stream()
                .collect(Collectors.toMap(TeamPrice::getTeamId, TeamPrice::getPrice));
    }

    private static long holdingsValue(List<Holding> holdings, Map<Long, Long> prices) {
        long sum = 0;
        for (Holding h : holdings) {
            sum += (long) h.getQty() * prices.getOrDefault(h.getTeamId(), 0L);
        }
        return sum;
    }
}
