package com.kboexchange.analytics.purge.service;

import com.kboexchange.analytics.event.repository.EventRawRepository;
import com.kboexchange.analytics.event.repository.IngestDailyRepository;
import com.kboexchange.analytics.event.repository.UserIdentityRepository;
import com.kboexchange.analytics.global.common.DbTime;
import com.kboexchange.analytics.global.config.AnalyticsProperties;
import com.kboexchange.analytics.job.domain.JobNames;
import com.kboexchange.analytics.job.service.JobRunner;
import com.kboexchange.analytics.signup.repository.SignupFunnelDailyRepository;
import com.kboexchange.analytics.summary.repository.DailySummaryRepository;
import com.kboexchange.domain.global.KoreaTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * 분석 데이터 삭제(docs/api/analytics.md '배치', docs/screens.md USR-03·MY-01 ④). 익명으로 남기지 않고 지운다.
 *
 * <ul>
 *   <li>탈퇴(03:30): 어제까지 탈퇴한 사람의 원본·식별자 연결·일간 요약·구단 조회 기록. 계정 행이 이미 없는 사용자 ID 의 행(고아)도 지운다</li>
 *   <li>철회(04:00): 지금 OFF 인 사람의 위 네 가지 전부. 다시 켠(ON) 사람은 다시 켜기 전의 기록</li>
 *   <li>보관 기간(04:50): 원본 90일, 가입 전 이탈·수집 상태 개수 1년</li>
 * </ul>
 * 모든 원본 행에는 세션 사용자 ID 가 들어 있어서(로그인 전 기록도 로그인한 사용자로 저장한다) 사용자 ID 로 지우면
 * 그 사람에게 연결된 기기의 기록까지 지워진다. 같은 기기를 쓴 다른 계정의 기록은 그 계정 것이라 남긴다.
 */
@Service
public class AnalyticsPurgeService {

    private static final Logger log = LoggerFactory.getLogger(AnalyticsPurgeService.class);

    private record OnUser(long userId, Instant changedAt) {
    }

    private final EventRawRepository eventRawRepository;
    private final UserIdentityRepository identityRepository;
    private final DailySummaryRepository summaryRepository;
    private final SignupFunnelDailyRepository funnelRepository;
    private final IngestDailyRepository ingestDailyRepository;
    private final JobRunner jobRunner;
    private final AnalyticsProperties properties;
    private final JdbcClient jdbc;

    public AnalyticsPurgeService(EventRawRepository eventRawRepository,
                                 UserIdentityRepository identityRepository,
                                 DailySummaryRepository summaryRepository,
                                 SignupFunnelDailyRepository funnelRepository,
                                 IngestDailyRepository ingestDailyRepository,
                                 JobRunner jobRunner,
                                 AnalyticsProperties properties,
                                 JdbcClient jdbc) {
        this.eventRawRepository = eventRawRepository;
        this.identityRepository = identityRepository;
        this.summaryRepository = summaryRepository;
        this.funnelRepository = funnelRepository;
        this.ingestDailyRepository = ingestDailyRepository;
        this.jobRunner = jobRunner;
        this.properties = properties;
        this.jdbc = jdbc;
    }

    /** 한 사람의 분석 데이터를 모두 지운다. 동의 행은 domain 이 지운다(탈퇴) 또는 남긴다(철회). */
    public void purgeUser(long userId) {
        int raw = eventRawRepository.deleteByUserId(userId, properties.deleteChunkSize());
        int identity = identityRepository.deleteByUserId(userId);
        int summary = summaryRepository.deleteByUserId(userId);
        if (raw + identity + summary > 0) {
            log.info("분석 데이터 삭제: userId={}, 원본 {}행, 연결 {}행, 요약 {}행", userId, raw, identity, summary);
        }
    }

    /**
     * 탈퇴 다음 날 삭제. 기준 시각의 한국 날짜 00:00 전에 탈퇴한 사용자와, 계정 행이 없는 사용자 ID 의 분석 행을 지운다.
     * 업무 데이터 삭제(WithdrawnUserPurgeService)보다 먼저 부른다. 지운 사용자 수.
     */
    public int purgeWithdrawn(Instant now) {
        Instant cutoff = KoreaTime.startOfDay(now);
        Set<Long> targets = new TreeSet<>(jdbc.sql(
                        "SELECT id FROM tb_users WHERE withdrawn_at IS NOT NULL AND withdrawn_at < :cutoff")
                .param("cutoff", DbTime.toDb(cutoff))
                .query(Long.class)
                .list());
        Set<Long> withData = new HashSet<>(eventRawRepository.distinctUserIds());
        withData.addAll(identityRepository.distinctUserIds());
        withData.addAll(summaryRepository.distinctUserIds());
        Set<Long> existing = new HashSet<>(jdbc.sql("SELECT id FROM tb_users").query(Long.class).list());
        for (Long userId : withData) {
            if (!existing.contains(userId)) {
                targets.add(userId); // 고아: 계정은 지워졌는데 분석 행이 남은 경우
            }
        }
        targets.forEach(this::purgeUser);
        return targets.size();
    }

    /** 철회 삭제(04:00). 잠금을 잡고 돌았으면 true. 끝나면 tb_job_runs 에 완료 시각이 남는다(deletionPending 기준). */
    public boolean purgeRevoked() {
        return jobRunner.runLocked(JobNames.ANALYTICS_CONSENT_PURGE, properties.summaryLockTime(), () -> {
            List<Long> off = jdbc.sql("SELECT user_id FROM tb_analytics_consent WHERE state = 'OFF'")
                    .query(Long.class).list();
            Set<Long> withData = new HashSet<>(eventRawRepository.distinctUserIds());
            withData.addAll(identityRepository.distinctUserIds());
            withData.addAll(summaryRepository.distinctUserIds());
            int purged = 0;
            for (Long userId : off) {
                if (withData.contains(userId)) {
                    purgeUser(userId);
                    purged++;
                }
            }
            List<OnUser> on = jdbc.sql("SELECT user_id, changed_at FROM tb_analytics_consent WHERE state = 'ON'")
                    .query((rs, n) -> new OnUser(rs.getLong("user_id"),
                            DbTime.fromDb(rs.getObject("changed_at", LocalDateTime.class))))
                    .list();
            int trimmed = 0;
            for (OnUser u : on) {
                if (!withData.contains(u.userId())) {
                    continue;
                }
                LocalDate reOnDay = KoreaTime.dateOf(u.changedAt());
                int n = eventRawRepository.deleteReceivedBefore(u.userId(), u.changedAt(), properties.deleteChunkSize())
                        + identityRepository.deleteLinkedBefore(u.userId(), u.changedAt())
                        + summaryRepository.deleteBeforeDay(u.userId(), reOnDay);
                if (n > 0) {
                    trimmed++;
                }
            }
            log.info("사용 통계 철회 삭제: 꺼진 사용자 {}명, 다시 켠 사용자 {}명의 이전 기록", purged, trimmed);
        });
    }

    /** 보관 기간 삭제(04:50). 원본은 received_at 90일, 개수 테이블은 1년. */
    public boolean purgeExpired(Instant now) {
        return jobRunner.runLocked(JobNames.ANALYTICS_RETENTION, properties.summaryLockTime(), () -> {
            int raw = eventRawRepository.deleteReceivedBefore(now.minus(properties.rawRetention()),
                    properties.deleteChunkSize());
            LocalDate keepFrom = KoreaTime.dateOf(now).minusYears(properties.countRetentionYears());
            int funnel = funnelRepository.deleteBefore(keepFrom);
            int ingest = ingestDailyRepository.deleteBefore(keepFrom);
            log.info("분석 보관 기간 삭제: 원본 {}행, 가입 퍼널 {}행, 수집 상태 {}행", raw, funnel, ingest);
        });
    }
}
