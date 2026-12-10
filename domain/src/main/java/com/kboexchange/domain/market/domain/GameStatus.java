package com.kboexchange.domain.market.domain;

/** 경기 상태(tb_games.status). */
public enum GameStatus {
    /** 예정. 시작 시각이 지나도 수집기가 아직 바꾸지 않았을 수 있다. 마감 판정은 시각으로 한다. */
    SCHEDULED,
    /** 진행 중. */
    IN_PROGRESS,
    /** 종료 확정. 정산을 기다리거나 끝났다(settled_at). */
    FINAL,
    /** 취소(우천·노게임). 가격은 그대로, 거래는 바로 다시 연다. */
    CANCELED,
    /** 중단. 재개 경기가 정산될 때까지 거래를 멈춘다. */
    SUSPENDED
}
