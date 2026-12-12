package com.kboexchange.batch.collector.service;

import com.kboexchange.batch.collector.port.GameResultSource;
import com.kboexchange.batch.collector.port.SourceGame;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.GameType;
import com.kboexchange.domain.market.domain.PostseasonRound;
import com.kboexchange.domain.market.domain.Team;
import com.kboexchange.domain.market.repository.GameRepository;
import com.kboexchange.domain.market.repository.TeamRepository;
import com.kboexchange.domain.ops.service.OpsAlertService;
import com.kboexchange.domain.season.domain.Season;
import com.kboexchange.domain.season.repository.SeasonRepository;
import com.kboexchange.domain.settlement.domain.GameCanceled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 경기 수집기(docs/api/settlement.md '경기 결과 수집 포트'). 출처 포트에서 받은 경기를 (source, source_game_id)로
 * 넣거나 고친다. 출처와 상관없는 공통 규칙은 여기 있다.
 *
 * <ul>
 *   <li>시범경기는 저장하지 않는다. 출처가 EXHIBITION 으로 주거나, 그 시즌 정규시즌 개막일(tb_seasons.opening_date)보다
 *       앞선 경기(KST 경기일)는 시범경기로 본다. 개막일이 없는 시즌의 경기는 하나도 저장하지 않고 운영자에게 시즌마다
 *       1번 알린다(SEASON_OPENING_MISSING).</li>
 *   <li>tb_teams.code 로 매핑되지 않는 구단이 있는 경기(올스타전 등)는 저장하지 않고 INFO 로그만 남긴다.</li>
 *   <li>정산된 경기는 고치지 않는다. 출처 값이 정산 값과 다르면 WARN 로그.</li>
 *   <li>운영자가 수동으로 취소한 경기는 출처가 같은 날(KST)로 무엇을 주든 고치지 않는다. 출처가 계속 중단·진행으로 줘도
 *       거래가 다시 막히지 않게 하려는 것이다. 출처가 다른 날로 옮기면 다시 치르는 경기로 보고 수동 취소 표시를 지운 뒤
 *       새 일정으로 받는다.</li>
 *   <li>서스펜디드 보호: 시작한 적이 있는 경기(진행 중·중단으로 저장됐거나 점수가 있음)가 종료·취소가 아닌 채로
 *       다른 날(KST)로 옮겨지거나 출처가 SUSPENDED 를 주면 SUSPENDED 로 두고 일정만 재개 일정으로 바꾼다. 날짜가 옮겨지는
 *       순간 거래가 열려 중단 시점 점수를 보고 사는 일을 막는다(거래 마감은 미정산 SUSPENDED 를 날짜와 상관없이 막는다).
 *       시작한 적이 없는 경기의 날짜 변경은 일반 일정 변경이다. 시작했던 경기가 CANCELED(노게임)로 오면 CANCELED 다.</li>
 *   <li>final_at 은 FINAL 을 처음 본 시각이다(정산 지연 30분을 여기서 잰다).</li>
 * </ul>
 *
 * <p>경기 하나가 트랜잭션 하나다. 한 경기가 실패해도 나머지는 저장한다. 경기 행을 잠그고 고치므로 운영자 수동 입력·정산과
 * 겹치지 않는다.
 */
@Service
public class GameCollector {

    private static final Logger log = LoggerFactory.getLogger(GameCollector.class);

    private final GameResultSource source;
    private final GameRepository gameRepository;
    private final TeamRepository teamRepository;
    private final SeasonRepository seasonRepository;
    private final OpsAlertService opsAlertService;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transactionTemplate;

    public GameCollector(GameResultSource source,
                         GameRepository gameRepository,
                         TeamRepository teamRepository,
                         SeasonRepository seasonRepository,
                         OpsAlertService opsAlertService,
                         ApplicationEventPublisher events,
                         PlatformTransactionManager transactionManager) {
        this.source = source;
        this.gameRepository = gameRepository;
        this.teamRepository = teamRepository;
        this.seasonRepository = seasonRepository;
        this.opsAlertService = opsAlertService;
        this.events = events;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * 수집 결과.
     *
     * @param fetched   출처가 준 경기 수
     * @param created   새로 넣은 경기
     * @param updated   고친 경기
     * @param ignored   저장하지 않은 경기(시범경기, 개막일 없음, 구단 매핑 없음, 정산 끝남, 오류)
     */
    public record Result(int fetched, int created, int updated, int ignored) {
    }

    private enum Change { CREATED, UPDATED, UNCHANGED, IGNORED }

    /** 기간(KST 경기일)의 경기를 받아 넣거나 고친다. 출처가 실패하면 WARN 로그만 남기고 다음 주기에 다시 한다. */
    public Result collect(LocalDate fromKst, LocalDate toKst, Instant now) {
        List<SourceGame> fetched;
        try {
            fetched = source.fetch(fromKst, toKst);
        } catch (RuntimeException e) {
            log.warn("경기 출처 호출 실패({}): {} ~ {}, {}", source.name(), fromKst, toKst, e.getClass().getSimpleName());
            return new Result(0, 0, 0, 0);
        }
        Map<String, Long> teamIdsByCode = teamRepository.findAll().stream()
                .collect(Collectors.toMap(Team::getCode, Team::getId));
        Map<Integer, Optional<LocalDate>> openingDates = new HashMap<>();
        TreeSet<Integer> seasonsWithoutOpening = new TreeSet<>();

        int created = 0;
        int updated = 0;
        int ignored = 0;
        for (SourceGame sg : fetched) {
            if (sg.gameType() == SourceGame.Type.EXHIBITION) {
                ignored++;
                continue;
            }
            LocalDate gameDate = KoreaTime.dateOf(sg.startsAt());
            Optional<LocalDate> opening = openingDates.computeIfAbsent(gameDate.getYear(),
                    year -> seasonRepository.findById(year).flatMap(Season::getOpeningDate));
            if (opening.isEmpty()) {
                seasonsWithoutOpening.add(gameDate.getYear());
                ignored++;
                continue;
            }
            if (gameDate.isBefore(opening.get())) {
                ignored++; // 개막일 전 경기는 시범경기다(출처가 정규시즌이라고 줘도)
                continue;
            }
            Long homeId = teamIdsByCode.get(sg.homeTeamCode());
            Long awayId = teamIdsByCode.get(sg.awayTeamCode());
            if (homeId == null || awayId == null || homeId.equals(awayId)) {
                log.info("구단 매핑이 없는 경기는 저장하지 않는다: {} {} {} vs {}",
                        source.name(), sg.sourceGameId(), sg.homeTeamCode(), sg.awayTeamCode());
                ignored++;
                continue;
            }
            try {
                Change change = transactionTemplate.execute(status -> upsert(sg, gameDate, homeId, awayId, now));
                switch (Objects.requireNonNull(change)) {
                    case CREATED -> created++;
                    case UPDATED -> updated++;
                    case IGNORED -> ignored++;
                    case UNCHANGED -> { }
                }
            } catch (RuntimeException e) {
                log.warn("경기 저장 실패, 다음 주기에 다시 한다: {} {}", source.name(), sg.sourceGameId(), e);
                ignored++;
            }
        }
        for (Integer year : seasonsWithoutOpening) {
            log.warn("{} 시즌 정규시즌 개막일(tb_seasons.opening_date)이 없어 그 시즌 경기를 저장하지 않았다", year);
            try {
                opsAlertService.raiseSeasonOpeningMissing(year, now);
            } catch (RuntimeException e) {
                log.warn("개막일 없음 알림을 만들지 못했다: {}", year, e);
            }
        }
        Result result = new Result(fetched.size(), created, updated, ignored);
        log.info("경기 수집({}): {} ~ {}, {}", source.name(), fromKst, toKst, result);
        return result;
    }

    private Change upsert(SourceGame sg, LocalDate gameDate, Long homeId, Long awayId, Instant now) {
        GameType type = sg.gameType() == SourceGame.Type.POSTSEASON ? GameType.POSTSEASON : GameType.REGULAR;
        PostseasonRound round = type == GameType.POSTSEASON ? sg.postseasonRound() : null;

        Optional<Game> found = gameRepository.findBySourceGameForUpdate(source.name(), sg.sourceGameId());
        if (found.isEmpty()) {
            Game game = Game.fromSource(source.name(), sg.sourceGameId(), gameDate, sg.startsAt(), homeId, awayId,
                    sg.doubleHeaderNo(), type, round, now);
            if (sg.status() != GameStatus.SCHEDULED) {
                game.applyStatus(sg.status(), sg.homeScore(), sg.awayScore(), now);
            }
            gameRepository.save(game);
            if (game.isCanceled()) {
                events.publishEvent(new GameCanceled(game.getId(), game.getGameDate()));
            }
            return Change.CREATED;
        }

        Game game = found.get();
        if (game.isSettled()) {
            if (game.getStatus() != sg.status() || !Objects.equals(game.getHomeScore(), sg.homeScore())
                    || !Objects.equals(game.getAwayScore(), sg.awayScore())) {
                log.warn("정산된 경기의 출처 값이 바뀌었다. 고치지 않는다: gameId={}, 정산 {} {}:{}, 출처 {} {}:{}",
                        game.getId(), game.getStatus(), game.getHomeScore(), game.getAwayScore(),
                        sg.status(), sg.homeScore(), sg.awayScore());
            }
            return Change.IGNORED;
        }
        if (!game.getHomeTeamId().equals(homeId) || !game.getAwayTeamId().equals(awayId)) {
            log.warn("출처의 구단이 저장된 경기와 다르다. 고치지 않는다: gameId={}, 저장 {} vs {}, 출처 {} vs {}",
                    game.getId(), game.getHomeTeamId(), game.getAwayTeamId(), homeId, awayId);
            return Change.IGNORED;
        }

        boolean dateMoved = !gameDate.equals(game.getGameDate());
        if (game.isManuallyCanceled()) {
            if (!dateMoved) {
                if (sg.status() != GameStatus.CANCELED) {
                    log.info("운영자가 취소한 경기라 출처 상태를 반영하지 않는다: gameId={}, 출처 {} {}:{}",
                            game.getId(), sg.status(), sg.homeScore(), sg.awayScore());
                }
                return Change.IGNORED;
            }
            game.clearManualCancel(now); // 다른 날로 옮겨졌다 = 다시 치르는 경기. 새 일정으로 받는다
            log.info("운영자가 취소한 경기를 출처가 {}로 옮겼다. 새 일정으로 받는다: gameId={}", gameDate, game.getId());
        }

        GameStatus before = game.getStatus();
        GameStatus target = sg.status();
        Integer homeScore = sg.homeScore();
        Integer awayScore = sg.awayScore();
        if (game.hasEverStarted() && target != GameStatus.FINAL && target != GameStatus.CANCELED) {
            if (dateMoved || target == GameStatus.SUSPENDED) {
                target = GameStatus.SUSPENDED; // 서스펜디드 보호: 재개 경기가 정산될 때까지 거래를 막는다
            } else if (target == GameStatus.SCHEDULED) {
                target = before; // 시작했던 경기를 예정으로 되돌리지 않는다(재개 일정이 예정으로 와도 중단 유지)
            }
            if (homeScore == null && awayScore == null) {
                homeScore = game.getHomeScore(); // 중단 시점 점수를 지우지 않는다
                awayScore = game.getAwayScore();
            }
        }

        boolean changed = false;
        if (dateMoved || !sg.startsAt().equals(game.getStartsAt())) {
            game.reschedule(gameDate, sg.startsAt(), now);
            changed = true;
        }
        if (type != game.getGameType() || round != game.getPostseasonRound()) {
            game.classify(type, round, now);
            changed = true;
        }
        if (target != before || !Objects.equals(homeScore, game.getHomeScore())
                || !Objects.equals(awayScore, game.getAwayScore())) {
            game.applyStatus(target, homeScore, awayScore, now);
            changed = true;
        }
        if (target == GameStatus.SUSPENDED && before != GameStatus.SUSPENDED) {
            log.info("서스펜디드로 저장: gameId={}, 재개 {} ({})", game.getId(), game.getGameDate(), game.getStartsAt());
        }
        if (target == GameStatus.CANCELED && before != GameStatus.CANCELED) {
            events.publishEvent(new GameCanceled(game.getId(), game.getGameDate()));
        }
        return changed ? Change.UPDATED : Change.UNCHANGED;
    }
}
