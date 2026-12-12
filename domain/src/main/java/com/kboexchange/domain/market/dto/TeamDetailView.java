package com.kboexchange.domain.market.dto;

import com.kboexchange.domain.market.domain.GameResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * 구단 상세(GET /api/teams/{teamId}?leagueId=). docs/screens.md MKT-02 ①~⑤.
 *
 * @param lastGame    마지막으로 결과가 난 경기(정산 완료 또는 취소). 없으면 null
 * @param series      개막가부터 경기일별 기준가. 첫 원소가 개막가
 * @param recentGames 최근 날짜들의 경기. 경기 없는 날도 한 줄
 * @param holding     내 보유. 0주면 null
 * @param cash        이 리그에서 내 현금(P)
 */
public record TeamDetailView(Instant serverTime,
                             TeamRowView team,
                             LastGame lastGame,
                             List<SeriesPoint> series,
                             List<RecentGame> recentGames,
                             Holding holding,
                             long cash) {

    public record LastGame(LocalDate gameDate, String opponentShortName, GameResult result, String score,
                           BigDecimal changePct) {
    }

    public record SeriesPoint(LocalDate gameDate, long price) {
    }

    /**
     * 최근 경기 한 줄. 경기가 없는 날은 gameId 부터 모두 null.
     *
     * @param changePct        그 경기로 바뀐 변동률. 아직 정산 전이면 null
     * @param dividendPerShare 주당 배당(P). 정산된 경기에서 이겼으면 그 경기의 주당 배당, 지거나 비기면 0, 미정산·취소면 null
     */
    public record RecentGame(LocalDate gameDate, Long gameId, String opponentShortName, GameResult result,
                             BigDecimal changePct, Long dividendPerShare) {
    }

    /**
     * 내 보유.
     *
     * @param valuation 평가액 = 수량 × 기준가
     * @param returnPct 평균 매수가 대비 수익률(%). 소수 둘째 자리
     */
    public record Holding(int qty, long avgBuyPrice, long valuation, BigDecimal returnPct) {
    }
}
