package com.kboexchange.domain.league.service;

import com.kboexchange.domain.league.domain.League;
import com.kboexchange.domain.league.domain.RankSnapshot;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.league.repository.RankSnapshotRepository;
import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.repository.GameRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 일간 수익률·순위 스냅샷(tb_rank_snapshots). 그날 경기가 모두 정산·취소된 직후 리그마다 지금 순위를 저장한다
 * (docs/api/settlement.md '순위 스냅샷'). 다음 날 03:00 전 수동 정산이 있으면 그 뒤 다시 찍어 덮어쓴다.
 *
 * <p>정산 커밋 뒤(이벤트)에 불리므로 새 트랜잭션에서 쓴다. 실패해도 정산은 이미 끝났고, 정산 배치가 다음 주기에
 * 빠진 날짜를 채운다({@link #fillMissing}).
 */
@Service
public class RankSnapshotService {

    private static final Logger log = LoggerFactory.getLogger(RankSnapshotService.class);

    private final GameRepository gameRepository;
    private final LeagueRepository leagueRepository;
    private final RankSnapshotRepository snapshotRepository;
    private final RankingService rankingService;

    public RankSnapshotService(GameRepository gameRepository,
                               LeagueRepository leagueRepository,
                               RankSnapshotRepository snapshotRepository,
                               RankingService rankingService) {
        this.gameRepository = gameRepository;
        this.leagueRepository = leagueRepository;
        this.snapshotRepository = snapshotRepository;
        this.rankingService = rankingService;
    }

    /**
     * 그날 경기가 다 끝났는지. 서스펜디드 경기는 재개일로 옮겨 가므로 세지 않는다.
     * 정산된 경기가 하나도 없으면(모두 취소) 가격이 그대로라 찍을 것이 없다.
     */
    public static boolean isDayComplete(List<Game> gamesOfDay) {
        List<Game> counted = gamesOfDay.stream().filter(g -> !g.isSuspended()).toList();
        return counted.stream().anyMatch(Game::isSettled)
                && counted.stream().allMatch(g -> g.isSettled() || g.isCanceled());
    }

    /**
     * 그날 경기가 다 끝났으면 모든 리그의 그날 스냅샷을 다시 쓴다.
     *
     * @return 쓴 행 수. 아직 다 끝나지 않았으면 0
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int snapshotIfDayComplete(LocalDate kstDate, Instant now) {
        if (!isDayComplete(gameRepository.findByGameDateOrderByStartsAtAscIdAsc(kstDate))) {
            return 0;
        }
        int written = 0;
        for (League league : leagueRepository.findAll()) {
            snapshotRepository.deleteByLeagueIdAndKstDate(league.getId(), kstDate);
            List<RankSnapshot> rows = rankingService.liveScores(league.getId()).stream()
                    .map(s -> new RankSnapshot(league.getId(), s.member().getUserId(), s.member().getId(), kstDate,
                            s.totalAssets(), s.returnPct(), s.rank(), now))
                    .toList();
            snapshotRepository.saveAll(rows);
            written += rows.size();
        }
        log.info("순위 스냅샷: {} 리그 {}행", kstDate, written);
        return written;
    }

    /** 그날 스냅샷이 하나도 없고 경기가 다 끝났으면 찍는다. 이벤트 처리가 실패했을 때 정산 배치가 메운다. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int fillMissing(LocalDate kstDate, Instant now) {
        if (snapshotRepository.existsByKstDate(kstDate)) {
            return 0;
        }
        return snapshotIfDayComplete(kstDate, now);
    }
}
