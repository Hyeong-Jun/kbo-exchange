package com.kboexchange.domain.market.domain;

/** 거래 정지 이유. 화면 문구는 프런트가 고른다. */
public enum HaltReason {
    /** 경기가 시작됐고 아직 끝나지 않았다(중단된 경기 포함). */
    IN_GAME,
    /** 경기는 끝났고 정산을 기다린다. */
    SETTLING,
    /** 경기 종료 뒤 허용 시간이 지나도 정산이 끝나지 않았다. */
    SETTLEMENT_DELAYED
}
