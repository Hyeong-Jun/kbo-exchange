package com.kboexchange.domain.home.domain;

/**
 * 홈 화면의 시즌 상태(docs/api/home.md, docs/api/settlement.md '시즌 상태').
 * 1월 1일(KST)부터 정규시즌 첫 경기 시작 전까지 PRE_SEASON, 정규시즌 개막부터 한국시리즈 우승(4승) 정산까지 IN_SEASON,
 * 그 뒤 12월 31일까지 OFF_SEASON.
 */
public enum SeasonState {
    PRE_SEASON,
    IN_SEASON,
    OFF_SEASON
}
