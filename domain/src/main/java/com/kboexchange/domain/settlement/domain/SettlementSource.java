package com.kboexchange.domain.settlement.domain;

/** 누가 정산했는지(tb_settlements.source). */
public enum SettlementSource {
    /** 수집한 결과로 정산 배치가. */
    COLLECTOR,
    /** 운영자가 공식 기록을 보고 직접 넣은 결과로(POST /api/admin/games/{gameId}/result). */
    ADMIN
}
