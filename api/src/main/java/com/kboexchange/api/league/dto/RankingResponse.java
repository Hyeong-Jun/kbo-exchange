package com.kboexchange.api.league.dto;

import com.kboexchange.domain.league.dto.RankingView;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * GET /api/leagues/{leagueId}/ranking 응답(docs/api/home.md '순위 응답').
 * 다른 사람의 현금·보유·총자산은 담지 않는다(LEG-01 ③). rankChange 는 스냅샷이 없으면 null.
 */
public record RankingResponse(Instant serverTime,
                              League league,
                              String basis,
                              LocalDate asOf,
                              Long myUserId,
                              List<Row> rows) {

    public record League(Long leagueId, String name, long memberCount, int maxMembers) {
    }

    public record Row(int rank, Long userId, String nickname, BigDecimal returnPct, Integer rankChange, Instant joinedAt) {
    }

    public static RankingResponse from(RankingView v) {
        return new RankingResponse(
                v.serverTime(),
                new League(v.league().leagueId(), v.league().name(), v.league().memberCount(), v.league().maxMembers()),
                v.ranking().basis().name(),
                v.ranking().asOf(),
                v.myUserId(),
                v.ranking().rows().stream()
                        .map(r -> new Row(r.rank(), r.userId(), r.nickname(), r.returnPct(), r.rankChange(), r.joinedAt()))
                        .toList());
    }
}
