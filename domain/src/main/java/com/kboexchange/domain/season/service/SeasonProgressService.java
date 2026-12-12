package com.kboexchange.domain.season.service;

import com.kboexchange.domain.home.domain.SeasonState;
import com.kboexchange.domain.market.domain.Game;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.GameType;
import com.kboexchange.domain.market.domain.PostseasonRound;
import com.kboexchange.domain.market.repository.GameRepository;
import com.kboexchange.domain.season.domain.Season;
import com.kboexchange.domain.season.repository.SeasonRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 시즌이 어디까지 왔는지. 홈 화면의 시즌 상태와 수집 배치의 호출 여부가 같은 판정을 쓴다
 * (docs/api/settlement.md '시즌 상태', '경기 결과 수집 포트').
 */
@Service
@Transactional(readOnly = true)
public class SeasonProgressService {

    private final SeasonRepository seasonRepository;
    private final GameRepository gameRepository;

    public SeasonProgressService(SeasonRepository seasonRepository, GameRepository gameRepository) {
        this.seasonRepository = seasonRepository;
        this.gameRepository = gameRepository;
    }

    /**
     * 시즌 상태(docs/api/settlement.md '시즌 상태'). 올해 정규시즌 경기가 시작 전이면 PRE_SEASON,
     * 올해 한국시리즈에서 4승한 구단이 있으면 OFF_SEASON, 그 밖에는 IN_SEASON. 홈(HOME-01)과 내 활동(USR-02)이 같이 쓴다.
     */
    public SeasonState seasonState(LocalDate today, Instant now) {
        int year = today.getYear();
        if (!gameRepository.existsBySeasonYearAndGameTypeAndStartsAtLessThanEqual(year, GameType.REGULAR, now)) {
            return SeasonState.PRE_SEASON;
        }
        return koreanSeriesOver(year) ? SeasonState.OFF_SEASON : SeasonState.IN_SEASON;
    }

    /** 그해 한국시리즈에서 4승한 구단이 있는지(정산된 경기만 센다. 무승부는 세지 않는다). */
    public boolean koreanSeriesOver(int year) {
        Map<Long, Integer> wins = new HashMap<>();
        for (Game g : gameRepository.findBySeasonYearAndPostseasonRoundAndSettledAtIsNotNull(year,
                PostseasonRound.KOREAN_SERIES)) {
            if (g.getHomeScore() == null || g.getAwayScore() == null || g.getHomeScore().equals(g.getAwayScore())) {
                continue;
            }
            Long winner = g.getHomeScore() > g.getAwayScore() ? g.getHomeTeamId() : g.getAwayTeamId();
            wins.merge(winner, 1, Integer::sum);
        }
        return wins.values().stream().anyMatch(w -> w >= 4);
    }

    /**
     * 5분 수집이 출처를 불러야 하는지. 정규시즌 개막일(tb_seasons)부터 한국시리즈가 끝날 때까지는 언제나 부른다.
     * 그 밖(비시즌, 개막일 입력 전)에는 어제·오늘(KST) 경기 중 정산도 취소도 안 된 것이 남아 있을 때만 부른다.
     * 비시즌에 출처를 5분마다 부르면 무료 요금제 하루 한도(100회)를 넘기 때문이다. 일정은 매일 06:00 동기화가 받는다.
     */
    public boolean shouldPollResults(LocalDate todayKst) {
        Optional<LocalDate> opening = seasonRepository.findById(todayKst.getYear()).flatMap(Season::getOpeningDate);
        if (opening.isPresent() && !todayKst.isBefore(opening.get()) && !koreanSeriesOver(todayKst.getYear())) {
            return true;
        }
        return gameRepository.existsByGameDateBetweenAndSettledAtIsNullAndStatusNot(
                todayKst.minusDays(1), todayKst, GameStatus.CANCELED);
    }
}
