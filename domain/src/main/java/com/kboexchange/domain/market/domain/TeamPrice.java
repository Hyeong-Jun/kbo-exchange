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

/**
 * 기준가 한 행. 테이블 tb_team_prices(논리 이름 team_prices).
 * 정산 배치가 경기마다 넣고, 그 구단의 가장 최근 행(id 가 큰 것)이 지금 기준가다.
 * 4단계는 읽기만 한다. 가격을 계산해 넣는 것은 5단계 정산 몫이다.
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
