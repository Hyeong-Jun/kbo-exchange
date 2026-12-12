package com.kboexchange.domain.ops.service;

import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.Team;
import com.kboexchange.domain.market.repository.GameRepository;
import com.kboexchange.domain.market.repository.TeamRepository;
import com.kboexchange.domain.market.service.MarketProperties;
import com.kboexchange.domain.ops.domain.AlertChannel;
import com.kboexchange.domain.ops.domain.OpsAlert;
import com.kboexchange.domain.ops.domain.OpsAlertType;
import com.kboexchange.domain.ops.repository.OpsAlertRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 운영자 알림(docs/api/settlement.md '정산 지연 알림'). 알림 행을 만들고 보낸 결과를 남긴다.
 * dedup_key 유일 제약이 '같은 알림은 1번만'을 지킨다. 실제 발송(웹훅)은 batch 가 한다.
 */
@Service
public class OpsAlertService {

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

    private final GameRepository gameRepository;
    private final TeamRepository teamRepository;
    private final OpsAlertRepository alertRepository;
    private final MarketProperties properties;

    public OpsAlertService(GameRepository gameRepository,
                           TeamRepository teamRepository,
                           OpsAlertRepository alertRepository,
                           MarketProperties properties) {
        this.gameRepository = gameRepository;
        this.teamRepository = teamRepository;
        this.alertRepository = alertRepository;
        this.properties = properties;
    }

    /** 종료 30분 뒤에도 정산이 안 된 경기마다 알림 행을 만든다. 이미 알림이 있는 경기는 건너뛴다. */
    @Transactional
    public List<OpsAlert> raiseDelayAlerts(Instant now) {
        Duration allowance = properties.settlementDelayAllowance();
        List<Game> delayed = gameRepository.findByStatusAndSettledAtIsNullOrderByFinalAtAscIdAsc(GameStatus.FINAL)
                .stream()
                .filter(g -> g.isSettlementDelayed(now, allowance))
                .filter(g -> !alertRepository.existsByDedupKey(
                        OpsAlert.dedupKey(OpsAlertType.SETTLEMENT_DELAYED, g.getId())))
                .toList();
        if (delayed.isEmpty()) {
            return List.of();
        }
        Map<Long, Team> teams = teamRepository.findAll().stream()
                .collect(Collectors.toMap(Team::getId, Function.identity()));
        List<OpsAlert> created = new ArrayList<>();
        for (Game game : delayed) {
            created.add(alertRepository.save(OpsAlert.settlementDelayed(game.getId(), delayMessage(game, teams, now), now)));
        }
        return created;
    }

    /**
     * 시작하고 unfinishedAfter(기본 6시간)가 지나도 종료(FINAL)·취소(CANCELED)되지 않은 미정산 경기마다 알림 행을 만든다.
     * 예정(SCHEDULED)·진행(IN_PROGRESS)·중단(SUSPENDED) 모두 대상이다. 중단 경기는 재개 일정으로 starts_at 이 바뀌면
     * 그 시각부터 다시 잰다(알림은 경기마다 1번이라 재개 뒤 다시 보내지는 않는다). 이미 알림이 있는 경기는 건너뛴다.
     */
    @Transactional
    public List<OpsAlert> raiseUnfinishedAlerts(Instant now, Duration unfinishedAfter) {
        List<Game> unfinished = gameRepository
                .findBySettledAtIsNullAndStatusNotInAndStartsAtBeforeOrderByStartsAtAscIdAsc(
                        EnumSet.of(GameStatus.FINAL, GameStatus.CANCELED), now.minus(unfinishedAfter))
                .stream()
                .filter(g -> !alertRepository.existsByDedupKey(
                        OpsAlert.dedupKey(OpsAlertType.GAME_UNFINISHED, g.getId())))
                .toList();
        if (unfinished.isEmpty()) {
            return List.of();
        }
        Map<Long, Team> teams = teamRepository.findAll().stream()
                .collect(Collectors.toMap(Team::getId, Function.identity()));
        List<OpsAlert> created = new ArrayList<>();
        for (Game game : unfinished) {
            created.add(alertRepository.save(
                    OpsAlert.gameUnfinished(game.getId(), unfinishedMessage(game, teams, now), now)));
        }
        return created;
    }

    /**
     * 출처가 준 시즌의 정규시즌 개막일이 없다는 알림. 시즌마다 1번만 만든다.
     *
     * @return 이번에 만들었으면 그 알림, 이미 있으면 empty
     */
    @Transactional
    public Optional<OpsAlert> raiseSeasonOpeningMissing(int seasonYear, Instant now) {
        if (alertRepository.existsByDedupKey(OpsAlert.dedupKey(OpsAlertType.SEASON_OPENING_MISSING, seasonYear))) {
            return Optional.empty();
        }
        return Optional.of(alertRepository.save(
                OpsAlert.seasonOpeningMissing(seasonYear, openingMissingMessage(seasonYear), now)));
    }

    /** 아직 못 보냈고 시도 횟수가 남은 알림. */
    @Transactional(readOnly = true)
    public List<OpsAlert> pendingAlerts() {
        return alertRepository.findBySentAtIsNullAndAttemptsLessThanOrderByIdAsc(OpsAlert.MAX_ATTEMPTS);
    }

    @Transactional
    public void markSent(Long alertId, AlertChannel channel, Instant now) {
        alertRepository.findById(alertId).ifPresent(a -> a.markSent(channel, now));
    }

    @Transactional
    public void markFailed(Long alertId, String error) {
        alertRepository.findById(alertId).ifPresent(a -> a.markFailed(error));
    }

    /**
     * 예: [정산 지연] 2026-04-05 LG vs 두산(경기 123) 종료 18:40 KST, 35분째 미정산. 다음 날 03:00까지 확정되지 않으면
     * 수동 정산: POST /api/admin/games/123/result. 개인정보는 넣지 않는다.
     */
    static String delayMessage(Game game, Map<Long, Team> teams, Instant now) {
        long minutes = Duration.between(game.getFinalAt(), now).toMinutes();
        return "[정산 지연] " + game.getGameDate() + " " + shortName(teams, game.getHomeTeamId()) + " vs "
                + shortName(teams, game.getAwayTeamId()) + "(경기 " + game.getId() + ") 종료 "
                + game.getFinalAt().atZone(KoreaTime.KST).format(HH_MM) + " KST, " + minutes
                + "분째 미정산. 다음 날 03:00까지 확정되지 않으면 수동 정산: POST /api/admin/games/" + game.getId()
                + "/result";
    }

    /**
     * 예: [경기 미종료] 2026-04-05 LG vs 두산(경기 123) 18:30 KST 시작, 6시간째 종료·취소되지 않음(상태 IN_PROGRESS).
     * 출처 수집을 확인하고, 다음 날 03:00까지 확정되지 않으면 수동 정산: POST /api/admin/games/123/result.
     * '시간째'는 알림 행을 만든 시각 기준이다(재시도해도 문구는 그대로). 개인정보는 넣지 않는다.
     */
    static String unfinishedMessage(Game game, Map<Long, Team> teams, Instant now) {
        long hours = Duration.between(game.getStartsAt(), now).toHours();
        return "[경기 미종료] " + game.getGameDate() + " " + shortName(teams, game.getHomeTeamId()) + " vs "
                + shortName(teams, game.getAwayTeamId()) + "(경기 " + game.getId() + ") "
                + game.getStartsAt().atZone(KoreaTime.KST).format(HH_MM) + " KST 시작, " + hours
                + "시간째 종료·취소되지 않음(상태 " + game.getStatus() + "). 출처 수집을 확인하고, "
                + "다음 날 03:00까지 확정되지 않으면 수동 정산: POST /api/admin/games/" + game.getId() + "/result";
    }

    /** 개막일을 넣는 SQL 을 함께 준다. 날짜는 운영자가 고쳐 넣는다. */
    static String openingMissingMessage(int seasonYear) {
        return "[개막일 없음] " + seasonYear + " 시즌 정규시즌 개막일이 없어 그 시즌 경기를 저장하지 않습니다. 개막일을 넣어 주세요: "
                + "INSERT INTO tb_seasons(season_year, opening_date, created_at, updated_at) VALUES (" + seasonYear
                + ",'" + seasonYear + "-MM-DD',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)) "
                + "ON DUPLICATE KEY UPDATE opening_date=VALUES(opening_date), updated_at=UTC_TIMESTAMP(6)";
    }

    private static String shortName(Map<Long, Team> teams, Long teamId) {
        Team team = teams.get(teamId);
        return team == null ? "?" : team.getShortName();
    }
}
