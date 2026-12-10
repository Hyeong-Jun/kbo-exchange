package com.kboexchange.domain.league.domain;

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
 * 일간 수익률·순위 스냅샷. 테이블 tb_rank_snapshots 의 한 행.
 *
 * <p>정산 배치(5단계)가 정산 뒤 리그마다 멤버 한 사람에 한 행씩 넣는다. 순위 화면(LEG-01)과 홈 총자산 카드는
 * 이 행이 있으면 '마지막 정산 기준'으로 읽고, 없으면 지금 값으로 계산한다(docs/api/home.md).
 * 6단계는 읽기만 하고 쓰지 않는다.
 */
@Entity
@Table(name = "tb_rank_snapshots")
public class RankSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "league_id", nullable = false)
    private Long leagueId;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "league_member_id", nullable = false)
    private Long leagueMemberId;

    /** 정산 기준일(한국 날짜). */
    @Column(name = "kst_date", nullable = false)
    private LocalDate kstDate;

    /** 그날 정산 뒤 총자산(P). */
    @Column(name = "total_assets", nullable = false)
    private long totalAssets;

    /** 시즌 수익률(%), 소수 둘째 자리. */
    @Column(name = "return_pct", nullable = false, precision = 8, scale = 2)
    private BigDecimal returnPct;

    /** 리그 안 순위(1부터). */
    @Column(name = "rank_no", nullable = false)
    private int rankNo;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** JPA 전용. */
    protected RankSnapshot() {
    }

    /** 정산 배치가 쓴다(5단계). 6단계에서는 테스트가 모양을 확인하는 데만 쓴다. */
    public RankSnapshot(Long leagueId, Long userId, Long leagueMemberId, LocalDate kstDate, long totalAssets,
                        BigDecimal returnPct, int rankNo, Instant createdAt) {
        this.leagueId = Objects.requireNonNull(leagueId, "leagueId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.leagueMemberId = Objects.requireNonNull(leagueMemberId, "leagueMemberId");
        this.kstDate = Objects.requireNonNull(kstDate, "kstDate");
        this.totalAssets = totalAssets;
        this.returnPct = Objects.requireNonNull(returnPct, "returnPct");
        if (rankNo < 1) {
            throw new IllegalArgumentException("순위는 1 이상이어야 합니다: " + rankNo);
        }
        this.rankNo = rankNo;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }

    public Long getId() {
        return id;
    }

    public Long getLeagueId() {
        return leagueId;
    }

    public Long getUserId() {
        return userId;
    }

    public Long getLeagueMemberId() {
        return leagueMemberId;
    }

    public LocalDate getKstDate() {
        return kstDate;
    }

    public long getTotalAssets() {
        return totalAssets;
    }

    public BigDecimal getReturnPct() {
        return returnPct;
    }

    public int getRankNo() {
        return rankNo;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
