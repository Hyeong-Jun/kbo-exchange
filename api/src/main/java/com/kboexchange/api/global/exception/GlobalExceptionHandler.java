package com.kboexchange.api.global.exception;

import com.kboexchange.domain.league.domain.AlreadyLeagueMemberException;
import com.kboexchange.domain.league.domain.InvalidLeagueNameException;
import com.kboexchange.domain.league.domain.InviteNotFoundException;
import com.kboexchange.domain.league.domain.LeagueFullException;
import com.kboexchange.domain.league.domain.LeagueNotFoundException;
import com.kboexchange.domain.league.domain.NotLeagueMemberException;
import com.kboexchange.domain.market.domain.GameNotFoundException;
import com.kboexchange.domain.market.domain.PriceNotAvailableException;
import com.kboexchange.domain.market.domain.TeamNotFoundException;
import com.kboexchange.domain.order.domain.ClientOrderIdConflictException;
import com.kboexchange.domain.settlement.domain.AlreadySettledException;
import com.kboexchange.domain.settlement.domain.GameNotStartedException;
import com.kboexchange.domain.settlement.domain.InvalidGameResultException;
import com.kboexchange.domain.user.domain.InvalidNicknameException;
import com.kboexchange.domain.user.domain.NotAdminException;
import com.kboexchange.domain.user.domain.RequiredAgreementMissingException;
import com.kboexchange.domain.user.domain.UserNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** 예외를 { code, message } 응답으로 바꾼다. 메시지는 사용자에게 보여 줄 한국어 문장이다. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApi(ApiException e) {
        return ResponseEntity.status(e.getStatus()).body(new ErrorResponse(e.getCode(), e.getMessage()));
    }

    @ExceptionHandler(RequiredAgreementMissingException.class)
    public ResponseEntity<ErrorResponse> handleRequiredAgreementMissing(RequiredAgreementMissingException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("REQUIRED_AGREEMENT_MISSING", "필수 약관에 모두 동의해야 가입할 수 있어요."));
    }

    /** 가입(USR-01 ⑤)과 닉네임 변경(MY-01 ⑤) 둘 다. 문구는 프런트 입력칸 안내와 같다(docs/api/auth.md '닉네임 규칙'). */
    @ExceptionHandler(InvalidNicknameException.class)
    public ResponseEntity<ErrorResponse> handleInvalidNickname(InvalidNicknameException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("INVALID_NICKNAME", "닉네임은 한글·영문·숫자 2~10자로 정해 주세요."));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ErrorResponse> handleInvalidRequest(Exception e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("INVALID_REQUEST", "요청 내용이 올바르지 않아요."));
    }

    // ---- 리그(docs/api/league.md) ----

    @ExceptionHandler(InvalidLeagueNameException.class)
    public ResponseEntity<ErrorResponse> handleInvalidLeagueName(InvalidLeagueNameException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("INVALID_LEAGUE_NAME", "리그 이름은 2~20자로 적어 주세요."));
    }

    @ExceptionHandler(LeagueNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleLeagueNotFound(LeagueNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("LEAGUE_NOT_FOUND", "리그를 찾을 수 없어요."));
    }

    @ExceptionHandler(NotLeagueMemberException.class)
    public ResponseEntity<ErrorResponse> handleNotLeagueMember(NotLeagueMemberException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ErrorResponse("NOT_LEAGUE_MEMBER", "이 리그의 멤버만 볼 수 있어요."));
    }

    @ExceptionHandler(InviteNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleInviteNotFound(InviteNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("INVITE_NOT_FOUND", "초대 코드가 올바르지 않아요. 다시 확인해 주세요."));
    }

    @ExceptionHandler(LeagueFullException.class)
    public ResponseEntity<ErrorResponse> handleLeagueFull(LeagueFullException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("LEAGUE_FULL", "이 리그는 정원이 다 찼어요."));
    }

    /** 이미 멤버면 프런트가 바로 그 리그로 갈 수 있게 leagueId 를 함께 준다. */
    @ExceptionHandler(AlreadyLeagueMemberException.class)
    public ResponseEntity<AlreadyMemberErrorResponse> handleAlreadyLeagueMember(AlreadyLeagueMemberException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new AlreadyMemberErrorResponse("ALREADY_MEMBER", "이미 참여하고 있는 리그예요.", e.getLeagueId()));
    }

    // ---- 시세·주문(docs/api/market.md) ----

    @ExceptionHandler(TeamNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleTeamNotFound(TeamNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("TEAM_NOT_FOUND", "구단을 찾을 수 없어요."));
    }

    /** 개막가가 아직 없다(시즌 시작 전). 주문을 받을 수 없다. */
    @ExceptionHandler(PriceNotAvailableException.class)
    public ResponseEntity<ErrorResponse> handlePriceNotAvailable(PriceNotAvailableException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("PRICE_NOT_AVAILABLE", "아직 기준가가 없어요. 시즌이 시작되면 거래할 수 있어요."));
    }

    @ExceptionHandler(ClientOrderIdConflictException.class)
    public ResponseEntity<ErrorResponse> handleClientOrderIdConflict(ClientOrderIdConflictException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("CLIENT_ORDER_ID_CONFLICT", "주문 번호가 겹쳤어요. 시트를 다시 열어 주세요."));
    }

    // ---- 운영자 수동 정산(docs/api/settlement.md '수동 정산 API') ----

    @ExceptionHandler(GameNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleGameNotFound(GameNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("GAME_NOT_FOUND", "경기를 찾을 수 없어요."));
    }

    @ExceptionHandler(AlreadySettledException.class)
    public ResponseEntity<ErrorResponse> handleAlreadySettled(AlreadySettledException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("ALREADY_SETTLED", "이미 정산된 경기예요."));
    }

    @ExceptionHandler(GameNotStartedException.class)
    public ResponseEntity<ErrorResponse> handleGameNotStarted(GameNotStartedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("GAME_NOT_STARTED", "아직 시작하지 않은 경기예요."));
    }

    @ExceptionHandler(InvalidGameResultException.class)
    public ResponseEntity<ErrorResponse> handleInvalidGameResult(InvalidGameResultException e) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("INVALID_SCORE", "결과가 올바르지 않아요. 상태와 점수를 확인해 주세요."));
    }

    /** 보안 설정이 먼저 막지만, 확인과 처리 사이에 권한이 빠진 경우 업무 규칙 쪽에서 한 번 더 막힌다. */
    @ExceptionHandler(NotAdminException.class)
    public ResponseEntity<ErrorResponse> handleNotAdmin(NotAdminException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new ErrorResponse("FORBIDDEN", "운영자만 할 수 있어요."));
    }

    /** 세션은 살아 있는데 계정이 없는 경우(삭제 배치 뒤). 다시 로그인하게 한다. */
    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleUserNotFound(UserNotFoundException e) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("UNAUTHORIZED", "로그인이 필요해요."));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception e) {
        log.error("처리하지 못한 오류", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("INTERNAL_ERROR", "잠시 문제가 생겼어요. 다시 시도해 주세요."));
    }
}
