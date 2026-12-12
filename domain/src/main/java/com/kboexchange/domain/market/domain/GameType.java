package com.kboexchange.domain.market.domain;

/**
 * 경기 종류(tb_games.game_type). 시범경기는 가격·배당에 반영하지 않으므로 저장하지 않는다(CLAUDE.md 도메인 규칙 '시즌').
 */
public enum GameType {
    /** 정규시즌. 시즌 시작(개막)은 이 종류의 첫 경기로 본다. */
    REGULAR,
    /** 포스트시즌. 라운드는 {@link PostseasonRound}. */
    POSTSEASON
}
