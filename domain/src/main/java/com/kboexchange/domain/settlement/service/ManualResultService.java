package com.kboexchange.domain.settlement.service;

import com.kboexchange.domain.admin.domain.AdminAuditLog;
import com.kboexchange.domain.admin.repository.AdminAuditLogRepository;
import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.domain.GameNotFoundException;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.repository.GameRepository;
import com.kboexchange.domain.settlement.domain.AlreadySettledException;
import com.kboexchange.domain.settlement.domain.GameCanceled;
import com.kboexchange.domain.settlement.domain.GameNotStartedException;
import com.kboexchange.domain.settlement.domain.GameSettlement;
import com.kboexchange.domain.settlement.domain.InvalidGameResultException;
import com.kboexchange.domain.settlement.domain.SettlementSource;
import com.kboexchange.domain.settlement.dto.ManualResultCommand;
import com.kboexchange.domain.settlement.dto.ManualResultOutcome;
import com.kboexchange.domain.user.domain.NotAdminException;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.domain.UserNotFoundException;
import com.kboexchange.domain.user.repository.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * 운영자 수동 정산(docs/api/settlement.md '수동 정산 API'). 다음 날 03:00까지 결과가 확정되지 않으면 운영자가
 * KBO 공식 기록을 보고 넣는다. 결과 저장, 정산, 감사 기록이 한 트랜잭션이다.
 *
 * <p>운영자인지는 요청마다 DB(tb_users.role)에서 읽는다. api 서버의 보안 설정도 같은 확인을 하지만,
 * 업무 규칙 쪽에서 한 번 더 막는다.
 */
@Service
public class ManualResultService {

    private final UserRepository userRepository;
    private final GameRepository gameRepository;
    private final GameSettlementService settlementService;
    private final AdminAuditLogRepository auditLogRepository;
    private final ApplicationEventPublisher eventPublisher;

    public ManualResultService(UserRepository userRepository,
                               GameRepository gameRepository,
                               GameSettlementService settlementService,
                               AdminAuditLogRepository auditLogRepository,
                               ApplicationEventPublisher eventPublisher) {
        this.userRepository = userRepository;
        this.gameRepository = gameRepository;
        this.settlementService = settlementService;
        this.auditLogRepository = auditLogRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * 경기 결과를 넣는다. FINAL 이면 바로 정산하고, CANCELED 면 취소로 바꿔 거래를 다시 연다.
     *
     * @throws NotAdminException           운영자가 아님
     * @throws GameNotFoundException       없는 경기
     * @throws AlreadySettledException     이미 정산된 경기
     * @throws GameNotStartedException     아직 시작하지 않은 경기
     * @throws InvalidGameResultException 상태가 FINAL·CANCELED 가 아니거나, FINAL 인데 점수가 없거나 음수
     */
    @Transactional
    public ManualResultOutcome input(ManualResultCommand command, Instant now) {
        User admin = userRepository.findById(command.adminUserId())
                .orElseThrow(() -> new UserNotFoundException(command.adminUserId()));
        if (!admin.isAdmin()) {
            throw new NotAdminException(admin.getId());
        }
        validate(command);

        Game game = gameRepository.findByIdForUpdate(command.gameId())
                .orElseThrow(() -> new GameNotFoundException(command.gameId()));
        if (game.isSettled()) {
            throw new AlreadySettledException(game.getId());
        }
        if (!game.hasStarted(now)) {
            throw new GameNotStartedException(game.getId());
        }

        String before = describe(game);
        ManualResultOutcome outcome;
        if (command.status() == GameStatus.FINAL) {
            game.applyStatus(GameStatus.FINAL, command.homeScore(), command.awayScore(), now);
            GameSettlement settlement = settlementService.settleLocked(game, SettlementSource.ADMIN, admin.getId(), now);
            outcome = new ManualResultOutcome(game.getId(), GameStatus.FINAL, true, settlement.getHomePriceAfter(),
                    settlement.getAwayPriceAfter(), settlement.getDividendPerShare());
        } else {
            game.applyStatus(GameStatus.CANCELED, null, null, now);
            eventPublisher.publishEvent(new GameCanceled(game.getId(), game.getGameDate()));
            outcome = new ManualResultOutcome(game.getId(), GameStatus.CANCELED, false, null, null, null);
        }
        auditLogRepository.save(new AdminAuditLog(admin.getId(), AdminAuditLog.ACTION_GAME_RESULT_INPUT,
                AdminAuditLog.TARGET_GAME, game.getId(),
                "{\"before\":" + before + ",\"after\":" + describe(game) + "}", command.ip(), now));
        return outcome;
    }

    private static void validate(ManualResultCommand command) {
        if (command.status() != GameStatus.FINAL && command.status() != GameStatus.CANCELED) {
            throw new InvalidGameResultException("넣을 수 있는 상태는 FINAL, CANCELED 뿐입니다: " + command.status());
        }
        if (command.status() == GameStatus.FINAL) {
            if (command.homeScore() == null || command.awayScore() == null) {
                throw new InvalidGameResultException("FINAL 은 두 점수가 있어야 합니다");
            }
            if (command.homeScore() < 0 || command.awayScore() < 0) {
                throw new InvalidGameResultException("점수는 0 이상이어야 합니다");
            }
        }
    }

    /** 감사 기록용 JSON. 값은 상태 이름, 숫자, ISO 시각뿐이라 따로 이스케이프하지 않는다. */
    private static String describe(Game game) {
        return "{\"status\":\"" + game.getStatus() + "\",\"homeScore\":" + game.getHomeScore()
                + ",\"awayScore\":" + game.getAwayScore() + ",\"finalAt\":"
                + (game.getFinalAt() == null ? "null" : "\"" + game.getFinalAt() + "\"") + "}";
    }
}
