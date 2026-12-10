package com.kboexchange.domain.home.domain;

/**
 * 홈 '오늘 경기' 카드의 상태(docs/screens.md HOME-01 ③). 취소 경기는 세지 않는다.
 * 판정 규칙은 거래 마감(TradingHaltService)과 같다: 시작 시각이 지났는지, 정산이 끝났는지.
 */
public enum TodayGamesState {
    /** 오늘(한국 날짜) 취소되지 않은 경기가 없다. 종일 거래 가능. */
    NO_GAME,
    /** 모두 시작 전. 칩은 가장 이른 경기까지 남은 시간. */
    BEFORE_FIRST,
    /** 하나라도 시작했고 아직 끝나지 않은 경기가 있다. */
    IN_PROGRESS,
    /** 시작한 경기는 모두 끝났고 정산을 기다린다('정산 대기'). */
    SETTLING,
    /** 오늘 경기가 모두 정산(또는 취소)됐다. 다시 거래할 수 있다. */
    DONE
}
