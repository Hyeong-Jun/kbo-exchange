package com.kboexchange.domain.home.domain;

/**
 * 홈 화면의 시즌 상태(docs/api/home.md). 시즌 구분(시범경기·정규시즌·포스트시즌·비시즌)은 아직 정하지 않았다(CLAUDE.md).
 * 6단계 임시 기준: 올해(한국 날짜) 경기가 하나도 없으면 PRE_SEASON, 있으면 IN_SEASON. OFF_SEASON 은 5단계 결정 뒤 쓴다.
 */
public enum SeasonState {
    PRE_SEASON,
    IN_SEASON,
    OFF_SEASON
}
