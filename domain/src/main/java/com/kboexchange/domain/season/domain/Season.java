package com.kboexchange.domain.season.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;

/**
 * 시즌. 테이블 tb_seasons, 연도마다 한 행(docs/api/settlement.md '테이블').
 *
 * <ul>
 *   <li>정규시즌 개막일(opening_date): 운영자가 시즌마다 SQL 로 넣는다. 수집기는 이 날 앞선 경기를 시범경기로 보고
 *       저장하지 않으며, 없으면 그 시즌 경기를 하나도 저장하지 않는다. 홈의 '개막까지 남은 날'도 이 값이다.</li>
 *   <li>1월 1일 초기화 기록(reset_at): 값이 있으면 그해 초기화가 끝났다. 초기화 잡은 이것으로 해마다 한 번만 돈다.</li>
 * </ul>
 */
@Entity
@Table(name = "tb_seasons")
public class Season {

    @Id
    @Column(name = "season_year")
    private Integer seasonYear;

    @Column(name = "opening_date")
    private LocalDate openingDate;

    @Column(name = "reset_at")
    private Instant resetAt;

    @Column(name = "reset_member_count")
    private Integer resetMemberCount;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** JPA 전용. */
    protected Season() {
    }

    private Season(int seasonYear, Instant now) {
        this.seasonYear = seasonYear;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    /** 개막일도 초기화 기록도 없는 빈 시즌 행. 초기화 잡이 행이 없을 때 만든다. */
    public static Season create(int seasonYear, Instant now) {
        return new Season(seasonYear, now);
    }

    /** 운영자가 개막일을 넣는다(테스트·운영 SQL 과 같은 일). 개막일은 그 시즌 연도 안이어야 한다. */
    public void setOpeningDate(LocalDate newOpeningDate, Instant now) {
        if (newOpeningDate != null && newOpeningDate.getYear() != seasonYear) {
            throw new IllegalArgumentException("개막일이 시즌 연도와 다릅니다: " + seasonYear + ", " + newOpeningDate);
        }
        this.openingDate = newOpeningDate;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    /** 1월 1일 초기화를 했다고 적는다. */
    public void markReset(int memberCount, Instant now) {
        if (resetAt != null) {
            throw new IllegalStateException("이미 초기화한 시즌입니다: " + seasonYear);
        }
        this.resetAt = Objects.requireNonNull(now, "now");
        this.resetMemberCount = memberCount;
        this.updatedAt = now;
    }

    public boolean isReset() {
        return resetAt != null;
    }

    /** 이 날짜(KST 경기일)가 정규시즌 개막 전인지. 개막일이 없으면 판단할 수 없어 empty. */
    public Optional<Boolean> isBeforeOpening(LocalDate gameDate) {
        return Optional.ofNullable(openingDate).map(gameDate::isBefore);
    }

    public int getSeasonYear() {
        return seasonYear;
    }

    public Optional<LocalDate> getOpeningDate() {
        return Optional.ofNullable(openingDate);
    }

    public Instant getResetAt() {
        return resetAt;
    }

    public Integer getResetMemberCount() {
        return resetMemberCount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
