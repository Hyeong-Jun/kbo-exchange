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

/**
 * 경기. 테이블 tb_games(논리 이름 games)의 한 행.
 *
 * <p>4단계는 읽기만 한다. 일정·결과를 넣고 상태를 바꾸는 것은 5단계(수집 어댑터·정산·관리자 입력) 몫이다.
 * 거래 마감 판정에 필요한 질문(시작했는지, 정산이 끝났는지, 지연인지)만 메서드로 둔다.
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
