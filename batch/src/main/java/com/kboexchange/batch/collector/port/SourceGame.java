package com.kboexchange.batch.collector.port;

import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.PostseasonRound;

import java.time.Instant;
import java.util.Objects;

/**
 * 출처가 준 경기 한 개. 어댑터가 출처 형식을 이 모양으로 바꿔 준다.
 *
 * @param sourceGameId   출처 쪽 경기 ID
 * @param gameType       경기 종류. 출처가 시범경기를 가려 주면 EXHIBITION, 못 가리면 REGULAR 로 준다
 *                       (수집기가 tb_seasons.opening_date 로 한 번 더 가른다)
 * @param postseasonRound 포스트시즌 라운드. 정규시즌이면 null
 * @param homeTeamCode   홈 구단 코드(tb_teams.code)
 * @param awayTeamCode   원정 구단 코드(tb_teams.code)
 * @param doubleHeaderNo 더블헤더 순번. 단일 경기 0, 더블헤더 1·2
 * @param startsAt       시작 시각(UTC). 경기일(KST)은 이 값에서 나눈다
 * @param status         상태
 * @param homeScore      홈 점수. 없으면 null
 * @param awayScore      원정 점수. 없으면 null
 */
public record SourceGame(String sourceGameId,
                         Type gameType,
                         PostseasonRound postseasonRound,
                         String homeTeamCode,
                         String awayTeamCode,
                         int doubleHeaderNo,
                         Instant startsAt,
                         GameStatus status,
                         Integer homeScore,
                         Integer awayScore) {

    /** 출처 쪽 경기 종류. 시범경기는 저장하지 않는다. */
    public enum Type {
        EXHIBITION,
        REGULAR,
        POSTSEASON
    }

    public SourceGame {
        Objects.requireNonNull(sourceGameId, "sourceGameId");
        Objects.requireNonNull(gameType, "gameType");
        Objects.requireNonNull(startsAt, "startsAt");
        Objects.requireNonNull(status, "status");
    }
}
