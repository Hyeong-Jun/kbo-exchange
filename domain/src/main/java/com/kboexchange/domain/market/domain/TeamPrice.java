package com.kboexchange.domain.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * 기준가 한 행. 테이블 tb_team_prices(논리 이름 team_prices).
 * 정산 배치가 경기마다 넣고, 그 구단의 가장 최근 행(id 가 큰 것)이 지금 기준가다.
 * 정산(경기 행)과 1월 1일 시즌 초기화(개막가 행)만 넣는다. 행은 고치지 않는다.
 */
@Entity
@Table(name = "tb_team_prices")
public class TeamPrice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "team_id", nullable = false)
    private Long teamId;

    @Column(name = "season_year", nullable = false)
    private int seasonYear;

    /** 경기일(한국 날짜). 개막가는 시즌 시작일. */
    @Column(name = "price_date", nullable = false)
    private LocalDate priceDate;

    /** 이 가격을 만든 경기. 개막가는 NULL. */
    @Column(name = "game_id")
    private Long gameId;

    /** 기준가(P). 정수. */
    @Column(name = "price", nullable = false)
    private long price;

    /** 직전 행 대비 변동률(%). 개막가는 0. */
    @Column(name = "change_pct", nullable = false, precision = 6, scale = 2)
    private BigDecimal changePct;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** JPA 전용. */
    protected TeamPrice() {
    }

    private TeamPrice(Long teamId, int seasonYear, LocalDate priceDate, Long gameId, long price, BigDecimal changePct,
                      Instant createdAt) {
        if (price <= 0) {
            throw new IllegalArgumentException("기준가는 0보다 커야 합니다: " + price);
        }
        this.teamId = Objects.requireNonNull(teamId, "teamId");
        this.seasonYear = seasonYear;
        this.priceDate = Objects.requireNonNull(priceDate, "priceDate");
        this.gameId = gameId;
        this.price = price;
        this.changePct = Objects.requireNonNull(changePct, "changePct");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    /** 경기 정산으로 생긴 가격 행. 변동률은 규칙이 정한 값(부호 있음)이다. */
    public static TeamPrice ofGame(Long teamId, int seasonYear, LocalDate gameDate, Long gameId, long price,
                                   BigDecimal changePct, Instant now) {
        return new TeamPrice(teamId, seasonYear, gameDate, Objects.requireNonNull(gameId, "gameId"), price, changePct,
                now);
    }

    /** 시즌 초기화의 개막가 행. 경기가 없고 변동률은 0. */
    public static TeamPrice opening(Long teamId, int seasonYear, LocalDate seasonStart, long price, Instant now) {
        return new TeamPrice(teamId, seasonYear, seasonStart, null, price, BigDecimal.ZERO.setScale(2), now);
    }

    public boolean isOpeningPrice() {
        return gameId == null;
    }

    public Long getId() {
        return id;
    }

    public Long getTeamId() {
        return teamId;
    }

    public int getSeasonYear() {
        return seasonYear;
    }

    public LocalDate getPriceDate() {
        return priceDate;
    }

    public Long getGameId() {
        return gameId;
    }

    public long getPrice() {
        return price;
    }

    public BigDecimal getChangePct() {
        return changePct;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
