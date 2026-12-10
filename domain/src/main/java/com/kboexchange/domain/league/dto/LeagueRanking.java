package com.kboexchange.domain.league.dto;

import com.kboexchange.domain.league.domain.RankBasis;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 리그 하나의 순위표. 홈 총자산 카드의 순위와 LEG-01 목록이 같은 객체에서 나온다(LEG-01 완료 기준).
 *
 * @param basis 스냅샷(SETTLED)인지 지금 계산(LIVE)인지
 * @param asOf  스냅샷 기준일. LIVE 면 null
 * @param rows  순위 순. 탈퇴한 멤버는 없다
 */
public record LeagueRanking(RankBasis basis, LocalDate asOf, List<Row> rows) {

    /**
     * 한 사람의 순위. 다른 사람의 현금·보유·총자산은 담지 않는다(LEG-01 ③).
     *
     * @param rankChange 지난주(7일 전 스냅샷) 대비 순위 변화. 양수가 상승. 스냅샷이 없으면 null
     */
    public record Row(int rank, Long userId, String nickname, BigDecimal returnPct, Integer rankChange, Instant joinedAt) {
    }

    public Optional<Row> rowOf(Long userId) {
        return rows.stream().filter(r -> r.userId().equals(userId)).findFirst();
    }
}
