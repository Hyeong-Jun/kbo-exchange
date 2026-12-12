package com.kboexchange.domain.settlement.domain;

import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.domain.GameStatus;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import org.springframework.data.domain.AbstractAggregateRoot;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 경기 하나의 정산(애그리거트 루트). 테이블 tb_settlements 한 행과 멤버별 내역(tb_member_settlements)이다.
 *
 * <p>DDD 는 정산에만 제대로 쓴다(CLAUDE.md). 정산 규칙(무엇을 정산할 수 있는지, 두 구단 가격, 주당 배당, 멤버별 금액)은
 * 이 애그리거트가 만들고, 서비스는 잠금·저장·입금만 한다. 저장되면 {@link GameSettled} 이벤트가 나가고,
 * 커밋 뒤 순위 스냅샷이 이 이벤트를 받는다. 한 번 만든 정산은 고치지 않는다.
 */
@Entity
@Table(name = "tb_settlements")
public class GameSettlement extends AbstractAggregateRoot<GameSettlement> {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "game_id", nullable = false, unique = true)
    private Long gameId;

    /** 경기일(한국 날짜). 순위 스냅샷과 홈 '어제 정산'의 날짜. */
    @Column(name = "kst_date", nullable = false)
    private LocalDate kstDate;

    @Column(name = "price_rule_id", nullable = false)
    private Long priceRuleId;

    /** 이긴 구단. 무승부면 null. */
    @Column(name = "winner_team_id")
    private Long winnerTeamId;

    @Column(name = "home_change_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal homeChangePct;

    @Column(name = "away_change_pct", nullable = false, precision = 5, scale = 2)
    private BigDecimal awayChangePct;

    @Column(name = "home_price_before", nullable = false)
    private long homePriceBefore;

    @Column(name = "home_price_after", nullable = false)
    private long homePriceAfter;

    @Column(name = "away_price_before", nullable = false)
    private long awayPriceBefore;

    @Column(name = "away_price_after", nullable = false)
    private long awayPriceAfter;

    /** 이긴 구단 주당 배당(P). 무승부 0. */
    @Column(name = "dividend_per_share", nullable = false)
    private long dividendPerShare;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private SettlementSource source;

    /** 수동 정산한 운영자. 배치 정산이면 null. */
    @Column(name = "settled_by_user_id")
    private Long settledByUserId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @OneToMany(mappedBy = "settlement", cascade = CascadeType.PERSIST)
    private List<MemberSettlement> memberSettlements = new ArrayList<>();

    /** JPA 전용. */
    protected GameSettlement() {
    }

    /**
     * 경기 하나를 정산한다. 저장하면 {@link GameSettled} 가 나간다.
     *
     * @param game            잠근 경기 행. FINAL 이고 두 점수가 있어야 한다
     * @param homePriceBefore 홈 구단 경기 전 기준가
     * @param awayPriceBefore 원정 구단 경기 전 기준가
     * @param held            정산 시각에 두 구단 중 하나를 들고 있던 모든 리그의 보유
     * @param settledByUserId 수동 정산한 운영자. source 가 ADMIN 일 때만
     * @throws AlreadySettledException     이미 정산된 경기
     * @throws InvalidGameResultException 정산할 수 없는 결과
     */
    public static GameSettlement settle(Game game, Long priceRuleId, PriceChangeCalculator calculator,
                                        long homePriceBefore, long awayPriceBefore, List<HeldShares> held,
                                        SettlementSource source, Long settledByUserId, Instant now) {
        if (game.isSettled()) {
            throw new AlreadySettledException(game.getId());
        }
        problemOf(game).ifPresent(reason -> {
            throw new InvalidGameResultException(reason);
        });
        if ((source == SettlementSource.ADMIN) != (settledByUserId != null)) {
            throw new IllegalArgumentException("운영자 정산에만 운영자 ID 를 남깁니다: source=" + source);
        }
        PriceChangeCalculator.Outcome outcome = calculator.outcome(homePriceBefore, awayPriceBefore,
                game.getHomeScore(), game.getAwayScore());

        GameSettlement s = new GameSettlement();
        s.gameId = game.getId();
        s.kstDate = game.getGameDate();
        s.priceRuleId = Objects.requireNonNull(priceRuleId, "priceRuleId");
        s.winnerTeamId = switch (outcome.winner()) {
            case HOME -> game.getHomeTeamId();
            case AWAY -> game.getAwayTeamId();
            case DRAW -> null;
        };
        s.homeChangePct = outcome.homeChangePct();
        s.awayChangePct = outcome.awayChangePct();
        s.homePriceBefore = homePriceBefore;
        s.homePriceAfter = outcome.homePriceAfter();
        s.awayPriceBefore = awayPriceBefore;
        s.awayPriceAfter = outcome.awayPriceAfter();
        s.dividendPerShare = outcome.dividendPerShare();
        s.source = Objects.requireNonNull(source, "source");
        s.settledByUserId = settledByUserId;
        s.createdAt = Objects.requireNonNull(now, "now");

        for (HeldShares h : held) {
            boolean home = h.teamId().equals(game.getHomeTeamId());
            if (!home && !h.teamId().equals(game.getAwayTeamId())) {
                throw new IllegalArgumentException("이 경기에 없는 구단의 보유: teamId=" + h.teamId());
            }
            long before = home ? homePriceBefore : awayPriceBefore;
            long after = home ? s.homePriceAfter : s.awayPriceAfter;
            long perShare = h.teamId().equals(s.winnerTeamId) ? s.dividendPerShare : 0;
            s.memberSettlements.add(new MemberSettlement(s, h, before, after, perShare, now));
        }
        s.registerEvent(new GameSettled(game.getId(), game.getGameDate()));
        return s;
    }

    /**
     * 이 경기를 지금 정산할 수 없는 이유. 정산할 수 있으면 empty.
     * 출처가 틀린 값을 줬을 때 정산하지 않고 지연(→ 운영자 수동 정산)으로 넘기기 위한 검사다.
     */
    public static Optional<String> problemOf(Game game) {
        if (game.getStatus() != GameStatus.FINAL) {
            return Optional.of("종료 확정 전 경기: status=" + game.getStatus());
        }
        if (game.getHomeScore() == null || game.getAwayScore() == null) {
            return Optional.of("점수가 없음");
        }
        if (game.getHomeScore() < 0 || game.getAwayScore() < 0) {
            return Optional.of("음수 점수: " + game.getHomeScore() + ":" + game.getAwayScore());
        }
        if (game.getHomeTeamId().equals(game.getAwayTeamId())) {
            return Optional.of("홈과 원정이 같은 구단");
        }
        return Optional.empty();
    }

    /** 멤버 행 ID → 받을 배당 합계(P). 0 인 멤버는 없다. 들어간 순서. */
    public Map<Long, Long> dividendsByMember() {
        Map<Long, Long> sums = new LinkedHashMap<>();
        for (MemberSettlement m : memberSettlements) {
            if (m.getDividendAmount() > 0) {
                sums.merge(m.getLeagueMemberId(), m.getDividendAmount(), Long::sum);
            }
        }
        return sums;
    }

    /** 이 구단의 주당 배당. 이긴 구단이면 주당 배당, 아니면 0. */
    public long dividendPerShareFor(Long teamId) {
        return teamId.equals(winnerTeamId) ? dividendPerShare : 0;
    }

    public Long getId() {
        return id;
    }

    public Long getGameId() {
        return gameId;
    }

    public LocalDate getKstDate() {
        return kstDate;
    }

    public Long getPriceRuleId() {
        return priceRuleId;
    }

    public Long getWinnerTeamId() {
        return winnerTeamId;
    }

    public BigDecimal getHomeChangePct() {
        return homeChangePct;
    }

    public BigDecimal getAwayChangePct() {
        return awayChangePct;
    }

    public long getHomePriceBefore() {
        return homePriceBefore;
    }

    public long getHomePriceAfter() {
        return homePriceAfter;
    }

    public long getAwayPriceBefore() {
        return awayPriceBefore;
    }

    public long getAwayPriceAfter() {
        return awayPriceAfter;
    }

    public long getDividendPerShare() {
        return dividendPerShare;
    }

    public SettlementSource getSource() {
        return source;
    }

    public Long getSettledByUserId() {
        return settledByUserId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public List<MemberSettlement> getMemberSettlements() {
        return Collections.unmodifiableList(memberSettlements);
    }
}
