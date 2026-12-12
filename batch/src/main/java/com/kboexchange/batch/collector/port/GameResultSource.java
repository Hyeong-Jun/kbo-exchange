package com.kboexchange.batch.collector.port;

import java.time.LocalDate;
import java.util.List;

/**
 * 경기 일정·결과 출처 포트(docs/api/settlement.md '경기 결과 수집 포트'). 헥사고날 포트·어댑터는 여기와 웹 푸시
 * 두 곳에만 쓴다(README '구조 결정'). 출처마다 어댑터를 하나 만들고 설정 app.collector.source 로 고른다.
 */
public interface GameResultSource {

    /** 출처 이름. tb_games.source 에 들어간다(20자 이내). 같은 경기를 다시 찾는 키의 반쪽이다. */
    String name();

    /**
     * 기간(KST 경기일, 양 끝 포함)의 경기를 돌려준다. 실패하면 예외를 던진다(수집기가 로그를 남기고 다음 주기에 다시 한다).
     */
    List<SourceGame> fetch(LocalDate fromKst, LocalDate toKst);
}
