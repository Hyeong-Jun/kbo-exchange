package com.kboexchange.domain.market.domain;

/** 포스트시즌 라운드(tb_games.postseason_round). 시즌 끝은 한국시리즈에서 4승한 구단이 나온 때다. */
public enum PostseasonRound {
    WILDCARD,
    SEMI_PLAYOFF,
    PLAYOFF,
    KOREAN_SERIES
}
