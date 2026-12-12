package com.kboexchange.analytics.summary.service;

import com.kboexchange.analytics.event.domain.EventSource;
import com.kboexchange.analytics.global.config.AnalyticsProperties;
import com.kboexchange.analytics.job.domain.JobNames;
import com.kboexchange.analytics.job.service.JobRunner;
import com.kboexchange.analytics.summary.repository.DailySummaryRepository;
import com.kboexchange.analytics.summary.repository.DailySummaryRepository.BusinessCount;
import com.kboexchange.analytics.summary.repository.DailySummaryRepository.DailyRow;
import com.kboexchange.analytics.summary.repository.DailySummaryRepository.EventCount;
import com.kboexchange.analytics.summary.repository.DailySummaryRepository.TeamViews;
import com.kboexchange.domain.global.KoreaTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 일간 요약(docs/api/analytics.md '배치' 04:30). 어제·그제·사흘 전의 tb_user_daily_activity, tb_user_team_daily 를
 * 날짜마다 한 트랜잭션에서 지우고 다시 만든다. 기본키가 있어 두 번 돌아도 중복되지 않고,
 * tb_job_runs 잠금으로 동시에 돌지 않는다. 사흘보다 늦게 온 이벤트(late)는 넣지 않는다.
 */
@Service
public class DailyActivitySummaryService {

    private static final Logger log = LoggerFactory.getLogger(DailyActivitySummaryService.class);
    /** 다시 만드는 날 수(어제부터). 사흘보다 늦게 온 것은 late 라 이보다 앞은 바뀌지 않는다. */
    private static final int REBUILD_DAYS = 3;

    private final DailySummaryRepository repository;
    private final JobRunner jobRunner;
    private final AnalyticsProperties properties;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public DailyActivitySummaryService(DailySummaryRepository repository,
                                       JobRunner jobRunner,
                                       AnalyticsProperties properties,
                                       ObjectMapper objectMapper,
                                       PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.jobRunner = jobRunner;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** 잠금을 잡고 어제~사흘 전을 다시 만든다. 다른 실행이 돌고 있으면 false. */
    public boolean run(Instant now) {
        LocalDate today = KoreaTime.dateOf(now);
        return jobRunner.runLocked(JobNames.DAILY_ACTIVITY_SUMMARY, properties.summaryLockTime(), () -> {
            for (int i = REBUILD_DAYS; i >= 1; i--) {
                rebuild(today.minusDays(i));
            }
        });
    }

    /** 하루를 한 트랜잭션에서 지우고 다시 만든다. 만든 사용자 행 수. */
    public int rebuild(LocalDate day) {
        Integer rows = transactionTemplate.execute(status -> {
            repository.deleteDay(day);
            Map<Long, Acc> byUser = new HashMap<>();
            for (EventCount c : repository.eventCounts(day)) {
                Acc acc = byUser.computeIfAbsent(c.userId(), k -> new Acc());
                acc.events += c.count();
                String feature = "page_view".equals(c.name()) && c.screen() != null
                        ? "page_view:" + c.screen() : c.name();
                acc.features.merge(feature, c.count(), Long::sum);
                if (EventSource.SERVER.code().equals(c.source())) {
                    acc.server = true;
                }
            }
            for (BusinessCount b : repository.businessCounts(day)) {
                Acc acc = byUser.computeIfAbsent(b.userId(), k -> new Acc());
                if (b.orders() > 0 || b.joins() > 0) {
                    acc.server = true;
                    acc.business = true;
                }
            }
            byUser.forEach((userId, acc) -> repository.insertDaily(new DailyRow(userId, day, (int) acc.events,
                    objectMapper.writeValueAsString(acc.features), acc.server, acc.events > 0 || acc.business)));
            for (TeamViews views : repository.teamViews(day)) {
                repository.insertTeam(day, views);
            }
            return byUser.size();
        });
        log.info("일간 요약 {}: 사용자 {}명", day, rows);
        return rows == null ? 0 : rows;
    }

    private static final class Acc {
        long events;
        boolean server;
        boolean business;
        final Map<String, Long> features = new TreeMap<>();
    }
}
