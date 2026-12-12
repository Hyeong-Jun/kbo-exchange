package com.kboexchange.analytics.activity.service;

import com.kboexchange.analytics.activity.dto.MyActivityView;
import com.kboexchange.analytics.activity.dto.MyActivityView.BestTeam;
import com.kboexchange.analytics.activity.dto.MyActivityView.BoughtTeam;
import com.kboexchange.analytics.activity.dto.MyActivityView.DividendTeam;
import com.kboexchange.analytics.activity.dto.MyActivityView.Dividends;
import com.kboexchange.analytics.activity.dto.MyActivityView.SeriesPoint;
import com.kboexchange.analytics.activity.dto.MyActivityView.Trades;
import com.kboexchange.analytics.activity.dto.MyActivityView.ViewedTeam;
import com.kboexchange.analytics.activity.repository.MyActivityRepository;
import com.kboexchange.analytics.activity.repository.MyActivityRepository.Fill;
import com.kboexchange.analytics.activity.repository.MyActivityRepository.Snapshot;
import com.kboexchange.analytics.activity.repository.MyActivityRepository.Team;
import com.kboexchange.analytics.activity.repository.MyActivityRepository.TeamViewSum;
import com.kboexchange.analytics.job.domain.JobNames;
import com.kboexchange.analytics.job.repository.JobRunRepository;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.home.domain.SeasonState;
import com.kboexchange.domain.league.domain.League;
import com.kboexchange.domain.league.domain.LeagueNotFoundException;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.league.service.RankingService;
import com.kboexchange.domain.season.service.SeasonProgressService;
import com.kboexchange.domain.user.domain.AnalyticsConsent;
import com.kboexchange.domain.user.domain.ConsentState;
import com.kboexchange.domain.user.repository.AnalyticsConsentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 내 활동(USR-02, docs/api/analytics.md '내 활동 API'). 시즌 = 그해 1월 1일 ~ 12월 31일(KST).
 *
 * <ul>
 *   <li>수익률·순위·추이: 그 리그 tb_rank_snapshots</li>
 *   <li>거래: FILLED 주문. 배당: tb_member_settlements.dividend_amount</li>
 *   <li>가장 많이 번 구단: 매도 실현 손익(평균 단가, 4단계 보유와 같은 식) + 지금 보유 평가 손익 + 배당</li>
 *   <li>접속한 날·최장 연속·가장 많이 본 구단: 일간 요약(서버 기록만). 사용 통계가 ON 이 아니면 null</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class MyActivityService {

    private static final int TOP_BOUGHT = 3;

    private final MyActivityRepository repository;
    private final LeagueRepository leagueRepository;
    private final LeagueMemberRepository memberRepository;
    private final RankingService rankingService;
    private final SeasonProgressService seasonProgressService;
    private final AnalyticsConsentRepository consentRepository;
    private final JobRunRepository jobRuns;
    private final Clock clock;

    public MyActivityService(MyActivityRepository repository,
                             LeagueRepository leagueRepository,
                             LeagueMemberRepository memberRepository,
                             RankingService rankingService,
                             SeasonProgressService seasonProgressService,
                             AnalyticsConsentRepository consentRepository,
                             JobRunRepository jobRuns,
                             Clock clock) {
        this.repository = repository;
        this.leagueRepository = leagueRepository;
        this.memberRepository = memberRepository;
        this.rankingService = rankingService;
        this.seasonProgressService = seasonProgressService;
        this.consentRepository = consentRepository;
        this.jobRuns = jobRuns;
        this.clock = clock;
    }

    /**
     * @param season 연도. null 이면 올해(KST)
     * @throws LeagueNotFoundException  리그가 없음
     * @throws NotLeagueMemberException 그 리그 멤버가 아님
     */
    public MyActivityView activity(long userId, long leagueId, Integer season) {
        League league = leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
        if (!memberRepository.existsByLeagueIdAndUserId(leagueId, userId)) {
            throw new NotLeagueMemberException(leagueId, userId);
        }
        Instant now = clock.instant();
        LocalDate today = KoreaTime.dateOf(now);
        int year = season == null ? today.getYear() : season;
        LocalDate seasonStart = LocalDate.of(year, 1, 1);
        LocalDate seasonEnd = LocalDate.of(year, 12, 31);
        Instant from = seasonStart.atStartOfDay(KoreaTime.KST).toInstant();
        Instant to = seasonEnd.plusDays(1).atStartOfDay(KoreaTime.KST).toInstant();

        Map<Long, Team> teams = repository.teams();
        List<Snapshot> snapshots = repository.snapshots(leagueId, userId, seasonStart, seasonEnd);
        Snapshot last = snapshots.isEmpty() ? null : snapshots.get(snapshots.size() - 1);
        List<Fill> fills = repository.fills(leagueId, userId, from, to);
        Map<Long, Long> dividends = repository.dividendsByTeam(leagueId, userId, from, to);

        boolean consentOn = consentRepository.findById(userId).map(AnalyticsConsent::getState)
                .map(s -> s == ConsentState.ON).orElse(false);
        Integer activeDays = null;
        Integer longestStreak = null;
        ViewedTeam topViewed = null;
        if (consentOn) {
            List<LocalDate> days = repository.serverActivityDays(userId, seasonStart, seasonEnd);
            activeDays = days.size();
            longestStreak = longestStreak(days);
            topViewed = topViewed(repository.teamViews(userId, seasonStart, seasonEnd), teams);
        }

        return new MyActivityView(
                year,
                asOf(seasonStart, seasonEnd),
                seasonState(year, today, now).name(),
                new MyActivityView.League(league.getId(), league.getName(), rankingService.activeMemberCount(leagueId)),
                last == null ? null : last.returnPct(),
                last == null ? null : last.rank(),
                snapshots.stream().map(s -> new SeriesPoint(s.date(), s.returnPct(), s.rank())).toList(),
                trades(fills),
                dividends(dividends, teams),
                topBought(fills, teams),
                bestTeam(fills, dividends, repository.lastPrices(year), teams),
                activeDays,
                longestStreak,
                topViewed,
                consentOn ? ConsentState.ON.name() : ConsentState.OFF.name());
    }

    /** 일간 요약이 만든 마지막 날(완료 시각의 전날)을 시즌 안으로 자른다. */
    private LocalDate asOf(LocalDate seasonStart, LocalDate seasonEnd) {
        Optional<Instant> finished = jobRuns.lastFinishedAt(JobNames.DAILY_ACTIVITY_SUMMARY);
        if (finished.isEmpty()) {
            return null;
        }
        LocalDate lastDay = KoreaTime.dateOf(finished.get()).minusDays(1);
        if (lastDay.isBefore(seasonStart)) {
            return null;
        }
        return lastDay.isAfter(seasonEnd) ? seasonEnd : lastDay;
    }

    private SeasonState seasonState(int year, LocalDate today, Instant now) {
        if (year < today.getYear()) {
            return SeasonState.OFF_SEASON;
        }
        if (year > today.getYear()) {
            return SeasonState.PRE_SEASON;
        }
        return seasonProgressService.seasonState(today, now);
    }

    private static Trades trades(List<Fill> fills) {
        long buys = fills.stream().filter(f -> "BUY".equals(f.side())).count();
        return new Trades(fills.size(), buys, fills.size() - buys);
    }

    private static Dividends dividends(Map<Long, Long> byTeam, Map<Long, Team> teams) {
        long total = byTeam.values().stream().mapToLong(Long::longValue).sum();
        DividendTeam top = byTeam.entrySet().stream()
                .filter(e -> e.getValue() > 0)
                .max(Comparator.<Map.Entry<Long, Long>>comparingLong(Map.Entry::getValue)
                        .thenComparing(Map.Entry::getKey, Comparator.reverseOrder()))
                .map(e -> {
                    Team t = teams.get(e.getKey());
                    return new DividendTeam(e.getKey(), t.code(), t.shortName(), e.getValue());
                })
                .orElse(null);
        return new Dividends(total, top);
    }

    /** 매수 체결 횟수 상위 3(동점이면 구단 번호 순). */
    private static List<BoughtTeam> topBought(List<Fill> fills, Map<Long, Team> teams) {
        Map<Long, Long> counts = new HashMap<>();
        fills.stream().filter(f -> "BUY".equals(f.side())).forEach(f -> counts.merge(f.teamId(), 1L, Long::sum));
        return counts.entrySet().stream()
                .sorted(Comparator.<Map.Entry<Long, Long>>comparingLong(Map.Entry::getValue).reversed()
                        .thenComparing(Map.Entry::getKey))
                .limit(TOP_BOUGHT)
                .map(e -> {
                    Team t = teams.get(e.getKey());
                    return new BoughtTeam(e.getKey(), t.code(), t.shortName(), e.getValue());
                })
                .toList();
    }

    /** 구단별 (실현 손익 + 평가 손익 + 배당)이 가장 큰 구단. 같으면 구단 번호가 작은 쪽. 거래가 없으면 null. */
    static BestTeam bestTeam(List<Fill> fills, Map<Long, Long> dividends, Map<Long, Long> lastPrices,
                             Map<Long, Team> teams) {
        if (fills.isEmpty()) {
            return null;
        }
        final class Book {
            long qty;
            long avg;
            long realized;
            long bought;
        }
        Map<Long, Book> books = new LinkedHashMap<>();
        for (Fill f : fills) {
            Book b = books.computeIfAbsent(f.teamId(), k -> new Book());
            if ("BUY".equals(f.side())) {
                long total = b.qty * b.avg + (long) f.qty() * f.price();
                b.qty += f.qty();
                b.avg = Math.floorDiv(total, b.qty);
                b.bought += (long) f.qty() * f.price();
            } else {
                b.realized += (long) f.qty() * (f.price() - b.avg);
                b.qty -= f.qty();
                if (b.qty <= 0) {
                    b.qty = 0;
                    b.avg = 0;
                }
            }
        }
        List<BestTeam> candidates = new ArrayList<>();
        books.forEach((teamId, b) -> {
            Long price = lastPrices.get(teamId);
            long unrealized = price == null ? 0 : b.qty * (price - b.avg);
            long profit = b.realized + unrealized + dividends.getOrDefault(teamId, 0L);
            BigDecimal pct = b.bought == 0 ? null : BigDecimal.valueOf(profit * 100L)
                    .divide(BigDecimal.valueOf(b.bought), 1, RoundingMode.HALF_UP);
            Team t = teams.get(teamId);
            candidates.add(new BestTeam(teamId, t.code(), t.shortName(), profit, pct));
        });
        return candidates.stream()
                .max(Comparator.comparingLong(BestTeam::profit)
                        .thenComparing(BestTeam::teamId, Comparator.reverseOrder()))
                .orElse(null);
    }

    /** 날짜 목록(오름차순)에서 가장 긴 연속일. */
    static int longestStreak(List<LocalDate> days) {
        int best = 0;
        int run = 0;
        LocalDate previous = null;
        for (LocalDate d : days) {
            run = previous != null && previous.plusDays(1).equals(d) ? run + 1 : 1;
            best = Math.max(best, run);
            previous = d;
        }
        return best;
    }

    /** 조회 합계 1위. 같으면 마지막으로 본 시각이 늦은 쪽. */
    private static ViewedTeam topViewed(List<TeamViewSum> sums, Map<Long, Team> teams) {
        Map<String, Team> byCode = new HashMap<>();
        teams.values().forEach(t -> byCode.put(t.code(), t));
        return sums.stream()
                .filter(s -> byCode.containsKey(s.teamCode()))
                .max(Comparator.comparingLong(TeamViewSum::views).thenComparing(TeamViewSum::lastViewedAt))
                .map(s -> {
                    Team t = byCode.get(s.teamCode());
                    return new ViewedTeam(t.id(), t.code(), t.shortName(), s.views());
                })
                .orElse(null);
    }
}
