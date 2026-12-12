package com.kboexchange.domain.home.dto;

import com.kboexchange.domain.home.domain.SeasonState;
import com.kboexchange.domain.home.domain.TodayGamesState;
import com.kboexchange.domain.league.domain.RankBasis;
import com.kboexchange.domain.market.domain.GameStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * GET /api/home 응답 재료(docs/api/home.md '홈 응답'). 홈의 모든 숫자는 고른 리그 기준이다(HOME-01 ①).
 *
 * @param lastSettlement 올해 가장 최근 정산일의 내 정산 요약. 올해 정산이 없으면 null
 * @param daysToOpening  PRE_SEASON 이고 정규시즌 첫 경기 일정이 있을 때 그날까지 남은 날. 아니면 null
 */
public record HomeView(Instant serverTime,
                       LeagueInfo league,
                       Assets assets,
                       TodayGames todayGames,
                       List<HoldingRow> holdings,
                       LastSettlement lastSettlement,
                       SeasonState seasonState,
                       Integer daysToOpening) {

    public record LeagueInfo(Long leagueId, String name, long memberCount) {
    }

    /**
     * 총자산 카드(HOME-01 ②).
     *
     * @param rankAsOf 순위 기준일. LIVE 면 null
     */
    public record Assets(long cash,
                         long holdingsValue,
                         long totalAssets,
                         long initialCash,
                         BigDecimal returnPct,
                         int rank,
                         RankBasis rankBasis,
                         LocalDate rankAsOf) {
    }

    /**
     * 오늘 경기(HOME-01 ③).
     *
     * @param firstStartsAt 취소되지 않은 경기 중 가장 이른 시작 시각. 경기가 없으면 null
     */
    public record TodayGames(LocalDate kstDate, TodayGamesState state, Instant firstStartsAt, List<Game> games) {
    }

    /** 오늘 경기 한 줄. 내가 가진 구단은 화면이 굵게 쓴다. */
    public record Game(Long gameId,
                       Instant startsAt,
                       Long homeTeamId,
                       String homeShortName,
                       Long awayTeamId,
                       String awayShortName,
                       GameStatus status,
                       boolean iHoldHome,
                       boolean iHoldAway) {
    }

    /** 내 보유 한 줄(HOME-01 ④). 평가액 큰 순서. 등락은 직전 기준가 대비(시세 목록과 같은 값). */
    public record HoldingRow(Long teamId,
                             String shortName,
                             int qty,
                             long price,
                             long valuation,
                             BigDecimal changePct,
                             long changeAmount) {
    }

    /**
     * 어제 정산(HOME-01 ⑤). 올해 가장 최근 정산일 기준.
     *
     * @param state DONE, IN_PROGRESS(그날 경기 중 정산 대기), DELAYED(정산 지연)
     */
    public record LastSettlement(LocalDate kstDate, long priceChange, long dividend, long total, String state) {
    }
}
