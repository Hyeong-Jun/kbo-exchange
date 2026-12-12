package com.kboexchange.analytics.metric.service;

import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.event.dto.IngestDailyRow;
import com.kboexchange.analytics.event.repository.IngestDailyRepository;
import com.kboexchange.analytics.global.config.AnalyticsProperties;
import com.kboexchange.analytics.job.domain.JobNames;
import com.kboexchange.analytics.job.repository.JobRunRepository;
import com.kboexchange.analytics.metric.domain.MetricRange;
import com.kboexchange.analytics.metric.domain.SmallSample;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.Count;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.FeatureUsage;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.Funnel;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.FunnelStep;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.GameDay;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.GameDayPoint;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.Ingest;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.Rate;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.Retention;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.RetentionCell;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.RetentionRow;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.SignupDropoff;
import com.kboexchange.analytics.metric.dto.AdminAnalyticsView.Summary;
import com.kboexchange.analytics.metric.repository.MetricRepository;
import com.kboexchange.analytics.metric.repository.MetricRepository.FilledOrder;
import com.kboexchange.analytics.signup.domain.SignupFunnelStep;
import com.kboexchange.analytics.signup.repository.SignupFunnelDailyRepository;
import com.kboexchange.domain.global.KoreaTime;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 관리자 분석 지표(ADM-01 ①~⑨, docs/analytics-design.md '지표 정의와 집계'). 조회할 때 업무 테이블과 일간 요약에서
 * 계산하고 범위마다 5분 캐시한다. 내부 계정·지금 사용 통계가 ON 이 아닌 사용자·탈퇴자는 모든 분모와 분자에서 뺀다.
 *
 * <p>날짜는 한국 날짜, 한 주는 월요일 시작. '어제'까지가 집계 대상이다(일간 요약이 어제까지 만든다).
 * 활성 사용자 = 그날 has_user_activity 이거나 주문(거절 포함)·리그 참여를 한 사용자.
 */
@Service
public class AdminAnalyticsService {

    static final Duration FUNNEL_WINDOW = Duration.ofDays(7);
    private static final int RETENTION_WEEKS = 4;
    private static final int GAME_DAY_DAYS = 14;
    private static final LocalTime SUMMARY_DEADLINE = LocalTime.of(5, 0);
    /** 기능 사용률에 늘 보이는 기능(page_view:화면은 쓰인 화면만 더한다). */
    private static final List<String> FIXED_FEATURES = List.of(
            "team_view", "ranking_view", "league_view", "my_activity_view",
            "menu_click", "invite_share", "order_submit", "season_share", "buy", "sell");

    public static final List<String> FUNNEL_STEPS =
            List.of("SIGNUP", "LEAGUE", "FIRST_FILL", "SECOND_FILL", "HELD_AT_SETTLEMENT");

    private record Cached(Instant expiresAt, AdminAnalyticsView view) {
    }

    private final MetricRepository metrics;
    private final SignupFunnelDailyRepository funnelRepository;
    private final IngestDailyRepository ingestRepository;
    private final JobRunRepository jobRuns;
    private final AnalyticsProperties properties;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Map<MetricRange, Cached> cache = new ConcurrentHashMap<>();

    public AdminAnalyticsService(MetricRepository metrics,
                                 SignupFunnelDailyRepository funnelRepository,
                                 IngestDailyRepository ingestRepository,
                                 JobRunRepository jobRuns,
                                 AnalyticsProperties properties,
                                 ObjectMapper objectMapper,
                                 Clock clock) {
        this.metrics = metrics;
        this.funnelRepository = funnelRepository;
        this.ingestRepository = ingestRepository;
        this.jobRuns = jobRuns;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** 캐시가 살아 있으면 그 값, 아니면 계산해 5분 둔다. */
    public AdminAnalyticsView view(MetricRange range) {
        Instant now = clock.instant();
        Cached cached = cache.get(range);
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return cached.view();
        }
        AdminAnalyticsView view = compute(range, now);
        cache.put(range, new Cached(now.plus(properties.metricsCacheTtl()), view));
        return view;
    }

    public void clearCache() {
        cache.clear();
    }

    /** 캐시 없이 계산한다. */
    public AdminAnalyticsView compute(MetricRange range, Instant now) {
        LocalDate today = KoreaTime.dateOf(now);
        LocalDate yesterday = today.minusDays(1);
        LocalDate cohortFrom = range.cohortFrom(today);
        LocalDate cohortTo = MetricRange.cohortTo(today);

        Map<Long, Instant> eligible = metrics.eligibleUsers();
        LocalDate activeFrom = min(cohortFrom, yesterday.minusDays(34));
        Map<Long, Set<LocalDate>> active = new HashMap<>();
        for (MetricRepository.ActiveDay a : metrics.activeDays(activeFrom, yesterday)) {
            if (eligible.containsKey(a.userId())) {
                active.computeIfAbsent(a.userId(), k -> new HashSet<>()).add(a.day());
            }
        }
        Optional<LocalDate> dataStart = metrics.dataStart();
        Optional<Instant> summaryFinishedAt = jobRuns.lastFinishedAt(JobNames.DAILY_ACTIVITY_SUMMARY);

        Ingest ingest = ingest(yesterday, today, now, summaryFinishedAt.orElse(null));
        return new AdminAnalyticsView(
                summaryFinishedAt.orElse(null),
                range.code(),
                cohortFrom,
                cohortTo,
                ingest.warning(),
                summary(eligible, active, yesterday, dataStart),
                funnel(eligible, cohortFrom, cohortTo, now),
                signupDropoff(cohortFrom, cohortTo),
                ingest,
                retention(eligible, active, cohortFrom, cohortTo, yesterday),
                featureUsage(eligible, active, yesterday),
                gameDay(active, yesterday));
    }

    // ---- ③ 요약 ----

    private Summary summary(Map<Long, Instant> eligible, Map<Long, Set<LocalDate>> active, LocalDate yesterday,
                            Optional<LocalDate> dataStart) {
        Count dau = count(activeUsers(active, yesterday, yesterday),
                comparable(dataStart, yesterday.minusDays(7)) ? activeUsers(active, yesterday.minusDays(7), yesterday.minusDays(7)) : null);
        Count wau = count(activeUsers(active, yesterday.minusDays(6), yesterday),
                comparable(dataStart, yesterday.minusDays(13)) ? activeUsers(active, yesterday.minusDays(13), yesterday.minusDays(7)) : null);
        Count mau = count(activeUsers(active, yesterday.minusDays(27), yesterday),
                comparable(dataStart, yesterday.minusDays(34)) ? activeUsers(active, yesterday.minusDays(34), yesterday.minusDays(7)) : null);

        // D7: 7일째 날이 최근 7일(어제까지) 안에 든 가입자 중 그날 활성인 비율. 한 주 전 같은 창과 비교한다.
        long[] current = d7(eligible, active, yesterday.minusDays(13), yesterday.minusDays(7));
        long[] previous = d7(eligible, active, yesterday.minusDays(20), yesterday.minusDays(14));
        Double previousPct = previous[1] == 0 ? null : SmallSample.pct(previous[0], previous[1]);
        Rate d7 = new Rate(current[0], current[1], SmallSample.pct(current[0], current[1]),
                SmallSample.display(current[0], current[1]), previousPct,
                previous[1] == 0 ? null : SmallSample.trend(current[0], previous[0]));
        return new Summary(dau, wau, mau, d7);
    }

    private static boolean comparable(Optional<LocalDate> dataStart, LocalDate windowStart) {
        return dataStart.isPresent() && !windowStart.isBefore(dataStart.get());
    }

    private static Count count(long value, Long previous) {
        return new Count(value, previous, SmallSample.trend(value, previous));
    }

    /** 가입일이 [from, to]인 사람 중 가입일 + 7일째에 활성인 사람. {분자, 분모}. */
    private static long[] d7(Map<Long, Instant> eligible, Map<Long, Set<LocalDate>> active, LocalDate from, LocalDate to) {
        long numerator = 0;
        long denominator = 0;
        for (Map.Entry<Long, Instant> e : eligible.entrySet()) {
            LocalDate signup = KoreaTime.dateOf(e.getValue());
            if (signup.isBefore(from) || signup.isAfter(to)) {
                continue;
            }
            denominator++;
            if (active.getOrDefault(e.getKey(), Set.of()).contains(signup.plusDays(7))) {
                numerator++;
            }
        }
        return new long[]{numerator, denominator};
    }

    private static long activeUsers(Map<Long, Set<LocalDate>> active, LocalDate from, LocalDate to) {
        return active.values().stream().filter(days -> anyBetween(days, from, to)).count();
    }

    private static boolean anyBetween(Set<LocalDate> days, LocalDate from, LocalDate to) {
        for (LocalDate d : days) {
            if (!d.isBefore(from) && !d.isAfter(to)) {
                return true;
            }
        }
        return false;
    }

    // ---- ④ 가입 후 7일 퍼널 ----

    private Funnel funnel(Map<Long, Instant> eligible, LocalDate cohortFrom, LocalDate cohortTo, Instant now) {
        Map<Long, Instant> cohort = new LinkedHashMap<>();
        eligible.forEach((userId, createdAt) -> {
            LocalDate signup = KoreaTime.dateOf(createdAt);
            if (!signup.isBefore(cohortFrom) && !signup.isAfter(cohortTo) && !createdAt.plus(FUNNEL_WINDOW).isAfter(now)) {
                cohort.put(userId, createdAt);
            }
        });
        if (cohort.isEmpty()) {
            List<FunnelStep> empty = FUNNEL_STEPS.stream()
                    .map(s -> new FunnelStep(s, 0, 0, null, SmallSample.NOT_YET)).toList();
            return new Funnel(0, empty, null);
        }
        Instant from = cohort.values().stream().min(Comparator.naturalOrder()).orElseThrow();
        Instant to = cohort.values().stream().max(Comparator.naturalOrder()).orElseThrow().plus(FUNNEL_WINDOW);
        Map<Long, List<Instant>> joins = new HashMap<>();
        metrics.joins(from, to).forEach(j -> joins.computeIfAbsent(j.userId(), k -> new ArrayList<>()).add(j.joinedAt()));
        Map<Long, List<FilledOrder>> orders = new HashMap<>();
        metrics.filledOrders(from, to).forEach(o -> orders.computeIfAbsent(o.userId(), k -> new ArrayList<>()).add(o));
        List<Instant> settlements = metrics.settlementTimes(from, to);

        long league = 0;
        long firstFill = 0;
        long secondFill = 0;
        long settlementEligible = 0;
        long held = 0;
        for (Map.Entry<Long, Instant> e : cohort.entrySet()) {
            Instant start = e.getValue();
            Instant end = start.plus(FUNNEL_WINDOW);
            if (joins.getOrDefault(e.getKey(), List.of()).stream().anyMatch(t -> within(t, start, end))) {
                league++;
            }
            List<FilledOrder> fills = orders.getOrDefault(e.getKey(), List.of()).stream()
                    .filter(o -> within(o.createdAt(), start, end)).toList();
            if (!fills.isEmpty()) {
                firstFill++;
            }
            if (fills.size() >= 2) {
                secondFill++;
            }
            Optional<Instant> firstSettlement = settlements.stream().filter(t -> within(t, start, end)).findFirst();
            if (firstSettlement.isPresent()) {
                settlementEligible++;
                if (heldAt(fills, firstSettlement.get())) {
                    held++;
                }
            }
        }
        long eligibleCount = cohort.size();
        List<FunnelStep> steps = List.of(
                step("SIGNUP", eligibleCount, eligibleCount),
                step("LEAGUE", league, eligibleCount),
                step("FIRST_FILL", firstFill, eligibleCount),
                step("SECOND_FILL", secondFill, eligibleCount),
                step("HELD_AT_SETTLEMENT", held, settlementEligible));
        return new Funnel(eligibleCount, steps, lowestStep(steps));
    }

    private static boolean within(Instant t, Instant start, Instant end) {
        return !t.isBefore(start) && t.isBefore(end);
    }

    /** 시각 t 직전까지의 체결로 다시 쌓은 보유가 하나라도 있는지. */
    private static boolean heldAt(List<FilledOrder> fills, Instant t) {
        Map<String, Long> qty = new HashMap<>();
        for (FilledOrder o : fills) {
            if (!o.createdAt().isBefore(t)) {
                break;
            }
            long signed = "BUY".equals(o.side()) ? o.qty() : -o.qty();
            qty.merge(o.leagueMemberId() + ":" + o.teamId(), signed, Long::sum);
        }
        return qty.values().stream().anyMatch(q -> q > 0);
    }

    private static FunnelStep step(String name, long count, long denominator) {
        return new FunnelStep(name, count, denominator, SmallSample.pct(count, denominator),
                SmallSample.display(count, denominator));
    }

    /** 앞 단계 도달률 대비 이 단계 도달률이 가장 낮은 단계. 같으면 앞쪽. */
    private static String lowestStep(List<FunnelStep> steps) {
        String lowest = null;
        double lowestRatio = Double.MAX_VALUE;
        for (int i = 1; i < steps.size(); i++) {
            Double previous = steps.get(i - 1).pct();
            Double current = steps.get(i).pct();
            if (previous == null || current == null || previous == 0.0) {
                continue;
            }
            double ratio = current / previous;
            if (ratio < lowestRatio) {
                lowestRatio = ratio;
                lowest = steps.get(i).step();
            }
        }
        return lowest;
    }

    // ---- ⑤ 가입 전 이탈 ----

    private SignupDropoff signupDropoff(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            return new SignupDropoff(0, 0, 0, 0, 0);
        }
        Map<String, Long> sums = funnelRepository.sumBetween(from, to);
        long start = sums.getOrDefault(SignupFunnelStep.SIGNUP_START.name(), 0L);
        long cancel = sums.getOrDefault(SignupFunnelStep.SIGNUP_FAIL.name() + ":kakao_cancel", 0L);
        long other = sums.getOrDefault(SignupFunnelStep.SIGNUP_FAIL.name() + ":other", 0L);
        long authOk = sums.getOrDefault(SignupFunnelStep.KAKAO_AUTH_OK.name(), 0L);
        long done = sums.getOrDefault(SignupFunnelStep.SIGNUP_DONE.name(), 0L);
        return new SignupDropoff(start, cancel, Math.max(0, authOk - done), other, done);
    }

    // ---- ⑥ 수집 상태 ----

    private Ingest ingest(LocalDate yesterday, LocalDate today, Instant now, Instant summaryFinishedAt) {
        long server = 0;
        long client = 0;
        long dropped = 0;
        long late = 0;
        Map<String, Long> rejected = new TreeMap<>();
        for (IngestDailyRow row : ingestRepository.findByDay(yesterday)) {
            if (row.source() == EventSource.SERVER) {
                server += row.received();
            } else {
                client += row.received();
            }
            dropped += row.dropped();
            late += row.late();
            row.rejected().forEach((k, v) -> rejected.merge(k, v, Long::sum));
        }
        long received = server + client;
        long rejectedTotal = rejected.values().stream().mapToLong(Long::longValue).sum();
        double lateRatio = received == 0 ? 0.0 : Optional.ofNullable(SmallSample.pct(late, received)).orElse(0.0);
        boolean countIssue = received == 0
                ? dropped > 0 || rejectedTotal > 0
                : dropped * 100 >= received || rejectedTotal * 100 >= received;
        boolean summaryLate = !now.atZone(KoreaTime.KST).toLocalTime().isBefore(SUMMARY_DEADLINE)
                && (summaryFinishedAt == null || KoreaTime.dateOf(summaryFinishedAt).isBefore(today));
        return new Ingest(yesterday, server, client, dropped, rejected, lateRatio, summaryFinishedAt,
                countIssue || summaryLate);
    }

    // ---- ⑦ 주차별 유지율 ----

    private Retention retention(Map<Long, Instant> eligible, Map<Long, Set<LocalDate>> active,
                                LocalDate cohortFrom, LocalDate cohortTo, LocalDate yesterday) {
        TreeMap<LocalDate, List<LocalDate>> weeks = new TreeMap<>(); // 월요일 → 가입일들
        Map<LocalDate, List<Long>> weekUsers = new HashMap<>();
        eligible.forEach((userId, createdAt) -> {
            LocalDate signup = KoreaTime.dateOf(createdAt);
            if (signup.isBefore(cohortFrom) || signup.isAfter(cohortTo)) {
                return;
            }
            LocalDate monday = signup.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            weeks.computeIfAbsent(monday, k -> new ArrayList<>()).add(signup);
            weekUsers.computeIfAbsent(monday, k -> new ArrayList<>()).add(userId);
        });

        record Group(LocalDate start, String cohort, String label, List<Long> users) {
        }
        List<Group> groups = new ArrayList<>();
        Map<YearMonth, List<Long>> smallByMonth = new TreeMap<>();
        Map<YearMonth, LocalDate> smallMonthStart = new HashMap<>();
        for (LocalDate monday : weeks.keySet()) {
            List<Long> users = weekUsers.get(monday);
            if (users.size() >= SmallSample.MERGE_COHORT_BELOW) {
                LocalDate labelDay = monday.isBefore(cohortFrom) ? cohortFrom : monday;
                String cohort = monday.get(IsoFields.WEEK_BASED_YEAR) + "-W"
                        + String.format("%02d", monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
                groups.add(new Group(monday, cohort,
                        labelDay.getMonthValue() + "월 " + labelDay.getDayOfMonth() + "일 주", users));
            } else {
                YearMonth month = YearMonth.from(monday.isBefore(cohortFrom) ? cohortFrom : monday);
                smallByMonth.computeIfAbsent(month, k -> new ArrayList<>()).addAll(users);
                smallMonthStart.putIfAbsent(month, monday);
            }
        }
        long hidden = 0;
        for (Map.Entry<YearMonth, List<Long>> e : smallByMonth.entrySet()) {
            if (e.getValue().size() >= SmallSample.MERGE_COHORT_BELOW) {
                groups.add(new Group(smallMonthStart.get(e.getKey()), e.getKey().toString(),
                        e.getKey().getMonthValue() + "월(5명 미만 주 합침)", e.getValue()));
            } else {
                hidden += e.getValue().size();
            }
        }
        groups.sort(Comparator.comparing(Group::start).thenComparing(Group::cohort));

        List<RetentionRow> rows = new ArrayList<>();
        for (Group g : groups) {
            long size = g.users().size();
            List<RetentionCell> cells = new ArrayList<>();
            for (int week = 1; week <= RETENTION_WEEKS; week++) {
                int n = week;
                boolean complete = g.users().stream().allMatch(u ->
                        !KoreaTime.dateOf(eligible.get(u)).plusDays(7L * n + 6).isAfter(yesterday));
                if (!complete) {
                    // 아직 다 지나지 않은 칸: active 0, pct·level null, display "—"(프런트 스키마가 active 를 숫자로 받는다)
                    cells.add(new RetentionCell(week, 0L, size, null, SmallSample.NOT_YET, null));
                    continue;
                }
                long activeCount = g.users().stream().filter(u -> {
                    LocalDate signup = KoreaTime.dateOf(eligible.get(u));
                    return anyBetween(active.getOrDefault(u, Set.of()), signup.plusDays(7L * n), signup.plusDays(7L * n + 6));
                }).count();
                Double pct = SmallSample.pct(activeCount, size);
                cells.add(new RetentionCell(week, activeCount, size, pct, SmallSample.display(activeCount, size),
                        SmallSample.level(pct)));
            }
            rows.add(new RetentionRow(g.cohort(), g.label(), size, cells));
        }
        return new Retention(rows, hidden);
    }

    // ---- ⑧ 기능 사용률 ----

    private List<FeatureUsage> featureUsage(Map<Long, Instant> eligible, Map<Long, Set<LocalDate>> active,
                                            LocalDate yesterday) {
        LocalDate curFrom = yesterday.minusDays(6);
        LocalDate prevFrom = yesterday.minusDays(13);
        Map<String, Set<Long>> current = new HashMap<>();
        Map<String, Set<Long>> previous = new HashMap<>();
        for (MetricRepository.FeatureDay f : metrics.featureDays(prevFrom, yesterday)) {
            if (!eligible.containsKey(f.userId())) {
                continue;
            }
            Map<String, Set<Long>> target = f.day().isBefore(curFrom) ? previous : current;
            JsonNode features = objectMapper.readTree(f.featuresJson());
            for (String name : features.propertyNames()) {
                if (features.get(name).asLong(0) > 0) {
                    target.computeIfAbsent(name, k -> new HashSet<>()).add(f.userId());
                }
            }
        }
        for (MetricRepository.OrderSide o : metrics.orderSides(prevFrom, yesterday)) {
            if (!eligible.containsKey(o.userId())) {
                continue;
            }
            Map<String, Set<Long>> target = o.day().isBefore(curFrom) ? previous : current;
            target.computeIfAbsent("BUY".equals(o.side()) ? "buy" : "sell", k -> new HashSet<>()).add(o.userId());
        }
        long base = activeUsers(active, curFrom, yesterday);
        Set<String> names = new TreeSet<>(FIXED_FEATURES);
        current.keySet().stream().filter(k -> k.startsWith("page_view:")).forEach(names::add);
        previous.keySet().stream().filter(k -> k.startsWith("page_view:")).forEach(names::add);
        List<FeatureUsage> out = new ArrayList<>();
        for (String name : names) {
            long users = current.getOrDefault(name, Set.of()).size();
            long before = previous.getOrDefault(name, Set.of()).size();
            double pct = Optional.ofNullable(SmallSample.pct(users, base)).orElse(0.0);
            out.add(new FeatureUsage(name, users, pct, SmallSample.diffLabel(users, before)));
        }
        out.sort(Comparator.comparingLong(FeatureUsage::users).reversed().thenComparing(FeatureUsage::feature));
        return out;
    }

    // ---- ⑨ 경기일 비교(경기 종료 뒤 2시간 창은 MetricRepository.afterGameUsers 의 SQL 에 있다) ----

    private GameDay gameDay(Map<Long, Set<LocalDate>> active, LocalDate yesterday) {
        LocalDate from = yesterday.minusDays(GAME_DAY_DAYS - 1);
        Set<LocalDate> gameDays = new HashSet<>(metrics.gameDays(from, yesterday));
        Map<LocalDate, Set<Long>> afterGame = new HashMap<>();
        metrics.afterGameUsers(from, yesterday)
                .forEach(a -> afterGame.computeIfAbsent(a.gameDate(), k -> new HashSet<>()).add(a.userId()));
        List<GameDayPoint> days = new ArrayList<>();
        List<BigDecimal> ratios = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(yesterday); d = d.plusDays(1)) {
            LocalDate day = d;
            List<Long> dauUsers = active.entrySet().stream()
                    .filter(e -> e.getValue().contains(day)).map(Map.Entry::getKey).toList();
            boolean hasGame = gameDays.contains(day);
            days.add(new GameDayPoint(day, dauUsers.size(), hasGame));
            if (hasGame && !dauUsers.isEmpty()) {
                Set<Long> after = afterGame.getOrDefault(day, Set.of());
                long numerator = dauUsers.stream().filter(after::contains).count();
                ratios.add(BigDecimal.valueOf(numerator * 100L)
                        .divide(BigDecimal.valueOf(dauUsers.size()), 6, RoundingMode.HALF_UP));
            }
        }
        Double average = ratios.isEmpty() ? null : ratios.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(ratios.size()), 1, RoundingMode.HALF_UP).doubleValue();
        return new GameDay(days, average);
    }

    private static LocalDate min(LocalDate a, LocalDate b) {
        return a.isBefore(b) ? a : b;
    }

}
