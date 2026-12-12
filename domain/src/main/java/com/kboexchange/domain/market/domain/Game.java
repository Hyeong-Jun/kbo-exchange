package com.kboexchange.domain.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 경기. 테이블 tb_games(논리 이름 games)의 한 행.
 *
 * <p>일정·결과는 수집기(batch)가 넣고 바꾸며, 운영자 수동 입력(api)도 결과를 넣는다. 정산이 끝난 경기는 더 바꾸지 않는다.
 * 거래 마감 판정에 필요한 질문(시작했는지, 정산이 끝났는지, 지연인지)도 메서드로 둔다.
 */
@Entity
@Table(name = "tb_games")
public class Game {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "season_year", nullable = false)
    private int seasonYear;

    /** 경기일(한국 날짜). 서스펜디드 재개 시 재개일로 갱신된다. */
    @Column(name = "game_date", nullable = false)
    private LocalDate gameDate;

    /** 시작 시각(UTC). 이 시각부터 거래 마감. */
    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "home_team_id", nullable = false)
    private Long homeTeamId;

    @Column(name = "away_team_id", nullable = false)
    private Long awayTeamId;

    /** 더블헤더 순번. 단일 경기 0, 더블헤더 1·2. 컬럼이 TINYINT 라 byte 로 맞춘다. */
    @Column(name = "double_header_no", nullable = false)
    private byte doubleHeaderNo;

    /** 경기 종류. 시범경기는 저장하지 않는다. */
    @Enumerated(EnumType.STRING)
    @Column(name = "game_type", nullable = false, length = 12)
    private GameType gameType;

    /** 포스트시즌 라운드. 정규시즌은 null. */
    @Enumerated(EnumType.STRING)
    @Column(name = "postseason_round", length = 16)
    private PostseasonRound postseasonRound;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 12)
    private GameStatus status;

    @Column(name = "home_score")
    private Integer homeScore;

    @Column(name = "away_score")
    private Integer awayScore;

    /** 종료 확정 시각(UTC). 정산 지연 30분을 여기서 잰다. */
    @Column(name = "final_at")
    private Instant finalAt;

    /** 정산 완료 시각(UTC). NULL 이면 미정산. */
    @Column(name = "settled_at")
    private Instant settledAt;

    /** 운영자가 수동으로 취소한 시각(UTC). 있으면 수집기가 출처의 같은 날 상태로 되돌리지 않는다. */
    @Column(name = "manual_canceled_at")
    private Instant manualCanceledAt;

    @Column(name = "source", length = 20)
    private String source;

    @Column(name = "source_game_id", length = 50)
    private String sourceGameId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** JPA 전용. */
    protected Game() {
    }

    private Game(String source, String sourceGameId, LocalDate gameDate, Instant startsAt, Long homeTeamId,
                 Long awayTeamId, int doubleHeaderNo, GameType gameType, PostseasonRound postseasonRound, Instant now) {
        if (Objects.requireNonNull(homeTeamId, "homeTeamId").equals(Objects.requireNonNull(awayTeamId, "awayTeamId"))) {
            throw new IllegalArgumentException("홈과 원정이 같은 구단입니다: teamId=" + homeTeamId);
        }
        this.source = Objects.requireNonNull(source, "source");
        this.sourceGameId = Objects.requireNonNull(sourceGameId, "sourceGameId");
        this.gameDate = Objects.requireNonNull(gameDate, "gameDate");
        this.seasonYear = gameDate.getYear();
        this.startsAt = Objects.requireNonNull(startsAt, "startsAt");
        this.homeTeamId = homeTeamId;
        this.awayTeamId = awayTeamId;
        this.doubleHeaderNo = (byte) doubleHeaderNo;
        this.gameType = Objects.requireNonNull(gameType, "gameType");
        this.postseasonRound = postseasonRound;
        this.status = GameStatus.SCHEDULED;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    /** 수집기가 처음 본 경기. 예정 상태로 만든다. 결과는 {@link #applyStatus}로 넣는다. */
    public static Game fromSource(String source, String sourceGameId, LocalDate gameDate, Instant startsAt,
                                  Long homeTeamId, Long awayTeamId, int doubleHeaderNo, GameType gameType,
                                  PostseasonRound postseasonRound, Instant now) {
        return new Game(source, sourceGameId, gameDate, startsAt, homeTeamId, awayTeamId, doubleHeaderNo, gameType,
                postseasonRound, now);
    }

    /**
     * 일정을 바꾼다. 서스펜디드 경기가 재개 일정으로 오면 경기일과 시작 시각이 재개 쪽으로 바뀐다.
     *
     * @throws IllegalStateException 정산이 끝난 경기
     */
    public void reschedule(LocalDate newGameDate, Instant newStartsAt, Instant now) {
        requireNotSettled();
        this.gameDate = Objects.requireNonNull(newGameDate, "newGameDate");
        this.seasonYear = newGameDate.getYear();
        this.startsAt = Objects.requireNonNull(newStartsAt, "newStartsAt");
        this.updatedAt = now;
    }

    /** 경기 종류와 라운드를 바꾼다(출처가 고쳐 보낸 경우). */
    public void classify(GameType newGameType, PostseasonRound newRound, Instant now) {
        requireNotSettled();
        this.gameType = Objects.requireNonNull(newGameType, "newGameType");
        this.postseasonRound = newRound;
        this.updatedAt = now;
    }

    /**
     * 상태와 점수를 바꾼다. FINAL 을 처음 받은 시각이 종료 시각(final_at)이 되고, 정산 지연 30분을 여기서 잰다.
     * FINAL 이 아닌 상태로 돌아가면 종료 시각을 지운다. 취소는 점수를 지운다.
     * 점수가 이상해도(없음, 음수) 그대로 둔다. 정산이 검사해서 건너뛰고, 지연 뒤 운영자가 고친다.
     *
     * @throws IllegalStateException 정산이 끝난 경기
     */
    public void applyStatus(GameStatus newStatus, Integer newHomeScore, Integer newAwayScore, Instant now) {
        requireNotSettled();
        this.status = Objects.requireNonNull(newStatus, "newStatus");
        if (newStatus == GameStatus.CANCELED) {
            this.homeScore = null;
            this.awayScore = null;
        } else {
            this.homeScore = newHomeScore;
            this.awayScore = newAwayScore;
            this.manualCanceledAt = null; // 취소가 아니게 되면 수동 취소 표시도 의미가 없다
        }
        if (newStatus == GameStatus.FINAL) {
            if (this.finalAt == null) {
                this.finalAt = Objects.requireNonNull(now, "now");
            }
        } else {
            this.finalAt = null;
        }
        this.updatedAt = now;
    }

    /**
     * 운영자가 수동으로 취소한다. 수집기는 출처가 경기를 다른 날로 옮길 때까지 이 취소를 바꾸지 않는다
     * (출처가 중단·진행으로 계속 보내도 거래가 다시 막히지 않게).
     *
     * @throws IllegalStateException 정산이 끝난 경기
     */
    public void cancelManually(Instant now) {
        applyStatus(GameStatus.CANCELED, null, null, now);
        this.manualCanceledAt = now;
    }

    /** 출처가 수동 취소된 경기를 다른 날로 옮겼다(다시 치르는 경기). 수동 취소 표시를 지워 수집기가 다시 고치게 한다. */
    public void clearManualCancel(Instant now) {
        requireNotSettled();
        this.manualCanceledAt = null;
        this.updatedAt = now;
    }

    public boolean isManuallyCanceled() {
        return manualCanceledAt != null;
    }

    /** 정산 완료 표시. 정산 트랜잭션 안에서만 부른다. */
    public void markSettled(Instant now) {
        requireNotSettled();
        this.settledAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    private void requireNotSettled() {
        if (settledAt != null) {
            throw new IllegalStateException("정산이 끝난 경기는 바꾸지 않습니다: gameId=" + id);
        }
    }

    /** 이 구단이 홈인지 원정인지. 둘 다 아니면 예외. */
    public boolean isHomeFor(Long teamId) {
        if (teamId.equals(homeTeamId)) {
            return true;
        }
        if (teamId.equals(awayTeamId)) {
            return false;
        }
        throw new IllegalArgumentException("이 경기에 없는 구단: teamId=" + teamId + ", gameId=" + id);
    }

    /** 상대 구단 ID. */
    public Long opponentOf(Long teamId) {
        return isHomeFor(teamId) ? awayTeamId : homeTeamId;
    }

    /** 시작 시각이 지났는지. 상태(SCHEDULED)가 늦게 바뀌어도 시각으로 판단한다. */
    public boolean hasStarted(Instant now) {
        return !startsAt.isAfter(now);
    }

    public boolean isSettled() {
        return settledAt != null;
    }

    public boolean isCanceled() {
        return status == GameStatus.CANCELED;
    }

    public boolean isSuspended() {
        return status == GameStatus.SUSPENDED;
    }

    /**
     * 실제로 시작한 적이 있는지: 진행 중·중단·종료로 저장됐거나 점수가 들어왔다. 수집기가 출처의 날짜 변경을
     * 일정 변경으로 볼지 서스펜디드로 볼지 가르는 데 쓴다(시작 시각이 지났는지와는 다른 질문이다).
     */
    public boolean hasEverStarted() {
        return status == GameStatus.IN_PROGRESS || status == GameStatus.SUSPENDED || status == GameStatus.FINAL
                || homeScore != null || awayScore != null;
    }

    /** 두 점수가 모두 있는 종료 경기인지. 정산 대상의 기본 조건이다. */
    public boolean hasFinalScore() {
        return status == GameStatus.FINAL && homeScore != null && awayScore != null;
    }

    /** 정산을 기다리는 경기인지(취소도 아니고 정산도 안 됨). */
    public boolean awaitsSettlement() {
        return !isSettled() && !isCanceled();
    }

    /** 종료 확정 뒤 주어진 시간이 지나도록 정산이 안 됐는지(정산 지연). */
    public boolean isSettlementDelayed(Instant now, Duration allowance) {
        return status == GameStatus.FINAL && !isSettled() && finalAt != null
                && finalAt.plus(allowance).isBefore(now);
    }

    /**
     * 이 구단 입장의 결과. 종료 전이면 null.
     * 콜드게임도 정식 경기라 점수로 본다(docs/screens.md MKT-02 정산 규칙).
     */
    public GameResult resultFor(Long teamId) {
        if (status == GameStatus.CANCELED) {
            return GameResult.CANCELED;
        }
        if (status != GameStatus.FINAL || homeScore == null || awayScore == null) {
            return null;
        }
        int mine = isHomeFor(teamId) ? homeScore : awayScore;
        int theirs = isHomeFor(teamId) ? awayScore : homeScore;
        if (mine > theirs) {
            return GameResult.WIN;
        }
        return mine < theirs ? GameResult.LOSS : GameResult.DRAW;
    }

    /** '5:3' 같은 점수 문구. 이 구단 점수를 앞에 둔다. 점수가 없으면 null. */
    public String scoreTextFor(Long teamId) {
        if (homeScore == null || awayScore == null) {
            return null;
        }
        return isHomeFor(teamId) ? homeScore + ":" + awayScore : awayScore + ":" + homeScore;
    }

    public Long getId() {
        return id;
    }

    public int getSeasonYear() {
        return seasonYear;
    }

    public LocalDate getGameDate() {
        return gameDate;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public Long getHomeTeamId() {
        return homeTeamId;
    }

    public Long getAwayTeamId() {
        return awayTeamId;
    }

    public int getDoubleHeaderNo() {
        return doubleHeaderNo;
    }

    public GameType getGameType() {
        return gameType;
    }

    public PostseasonRound getPostseasonRound() {
        return postseasonRound;
    }

    public GameStatus getStatus() {
        return status;
    }

    public Integer getHomeScore() {
        return homeScore;
    }

    public Integer getAwayScore() {
        return awayScore;
    }

    public Instant getFinalAt() {
        return finalAt;
    }

    public Instant getSettledAt() {
        return settledAt;
    }

    public String getSource() {
        return source;
    }

    public String getSourceGameId() {
        return sourceGameId;
    }
}
