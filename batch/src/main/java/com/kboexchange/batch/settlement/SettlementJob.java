package com.kboexchange.batch.settlement;

import com.kboexchange.batch.collector.service.GameCollector;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.service.RankSnapshotService;
import com.kboexchange.domain.season.service.SeasonProgressService;
import com.kboexchange.domain.settlement.service.GameSettlementService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 수집 + 정산. 5분마다(KST) 어제·오늘 경기를 받고, 종료된 경기를 정산하고, 빠진 순위 스냅샷을 채운다
 * (docs/screens.md '배치는 5분마다', docs/api/settlement.md '정산 흐름').
 * 출처 호출은 시즌 기간(개막일 ~ 한국시리즈 끝)이거나 어제·오늘 미정산 경기가 남았을 때만 한다
 * ({@link SeasonProgressService#shouldPollResults}). 정산과 스냅샷은 DB 만 보므로 늘 돈다.
 * 순위 스냅샷은 정산 커밋 뒤 이벤트로 찍히고, 그게 실패했을 때만 여기서 메운다.
 */
@Component
public class SettlementJob {

    private static final Logger log = LoggerFactory.getLogger(SettlementJob.class);

    private final GameCollector collector;
    private final SeasonProgressService seasonProgressService;
    private final GameSettlementService settlementService;
    private final RankSnapshotService snapshotService;
    private final Clock clock;

    public SettlementJob(GameCollector collector,
                         SeasonProgressService seasonProgressService,
                         GameSettlementService settlementService,
                         RankSnapshotService snapshotService,
                         Clock clock) {
        this.collector = collector;
        this.seasonProgressService = seasonProgressService;
        this.settlementService = settlementService;
        this.snapshotService = snapshotService;
        this.clock = clock;
    }

    @Scheduled(cron = "0 */5 * * * *", zone = "Asia/Seoul")
    public void run() {
        Instant now = clock.instant();
        LocalDate today = KoreaTime.dateOf(now);
        if (seasonProgressService.shouldPollResults(today)) {
            collector.collect(today.minusDays(1), today, now);
        }

        GameSettlementService.SettleDueResult result = settlementService.settleDue(clock.instant());
        if (!result.settledGameIds().isEmpty() || !result.skippedGameIds().isEmpty()) {
            log.info("정산: 정산 {}, 건너뜀 {}", result.settledGameIds(), result.skippedGameIds());
        }
        for (LocalDate date : List.of(today.minusDays(1), today)) {
            try {
                snapshotService.fillMissing(date, clock.instant());
            } catch (RuntimeException e) {
                log.error("순위 스냅샷 채우기 실패: {}", date, e);
            }
        }
    }
}
