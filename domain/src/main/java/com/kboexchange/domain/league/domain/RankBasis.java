package com.kboexchange.domain.league.domain;

/** 순위를 어떤 값으로 매겼는지(docs/api/home.md). */
public enum RankBasis {
    /** 정산 스냅샷이 아직 없어 지금 현금·보유·기준가로 계산했다. */
    LIVE,
    /** 마지막 정산 때 저장한 스냅샷(tb_rank_snapshots) 기준. */
    SETTLED
}
