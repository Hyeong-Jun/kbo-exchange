package com.kboexchange.domain.season.service;

import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.market.domain.PriceRule;
import com.kboexchange.domain.market.domain.Team;
import com.kboexchange.domain.market.domain.TeamPrice;
import com.kboexchange.domain.market.repository.TeamPriceRepository;
import com.kboexchange.domain.market.repository.TeamRepository;
import com.kboexchange.domain.market.service.PriceRuleService;
import com.kboexchange.domain.order.repository.HoldingRepository;
import com.kboexchange.domain.season.domain.Season;
import com.kboexchange.domain.season.repository.SeasonRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

/**
 * 1월 1일 시즌 초기화(docs/api/settlement.md '1월 1일 시즌 초기화', CLAUDE.md 도메인 규칙 '시즌').
 *
 * <p>한 트랜잭션에서: 구단마다 새 시즌 개막가 행 → 모든 보유 삭제 → 모든 멤버의 현금과 시작 자금을 1월 1일에 유효한
 * 규칙의 시작 자금으로 → tb_seasons.reset_at. 주문, 정산 기록, 순위 스냅샷은 지우지 않는다(지난 시즌 기록과 결산 카드에
 * 쓴다). 시즌 행을 잠그고 reset_at 을 확인하므로 두 번 돌려도 한 번만 바뀐다. 운영자가 개막일을 넣으려고 시즌 행을 먼저
 * 만들어 두었어도(reset_at NULL) 그 행에 기록한다.
 */
@Service
public class SeasonResetService {

    private static final Logger log = LoggerFactory.getLogger(SeasonResetService.class);

    private final SeasonRepository seasonRepository;
    private final TeamRepository teamRepository;
    private final TeamPriceRepository priceRepository;
    private final HoldingRepository holdingRepository;
    private final LeagueMemberRepository memberRepository;
    private final PriceRuleService priceRuleService;
    private final SeasonProperties properties;

    public SeasonResetService(SeasonRepository seasonRepository,
                              TeamRepository teamRepository,
                              TeamPriceRepository priceRepository,
                              HoldingRepository holdingRepository,
                              LeagueMemberRepository memberRepository,
                              PriceRuleService priceRuleService,
                              SeasonProperties properties) {
        this.seasonRepository = seasonRepository;
        this.teamRepository = teamRepository;
        this.priceRepository = priceRepository;
        this.holdingRepository = holdingRepository;
        this.memberRepository = memberRepository;
        this.priceRuleService = priceRuleService;
        this.properties = properties;
    }

    /**
     * 초기화 결과.
     *
     * @param memberCount     자금을 돌린 멤버 수
     * @param holdingsDeleted 지운 보유 행 수
     */
    public record Result(int seasonYear, int memberCount, int holdingsDeleted) {
    }

    /**
     * 그 시각의 한국 연도에 초기화가 아직이면 한다. batch 가 매시 부르므로 서버가 자정에 꺼져 있었어도 켜지면 따라잡는다.
     *
     * @return 이번에 초기화했으면 결과, 이미 했으면 empty
     */
    @Transactional
    public Optional<Result> resetIfNeeded(Instant now) {
        int year = KoreaTime.dateOf(now).getYear();
        Season season = seasonRepository.findByIdForUpdate(year)
                .orElseGet(() -> seasonRepository.saveAndFlush(Season.create(year, now)));
        if (season.isReset()) {
            return Optional.empty();
        }
        LocalDate seasonStart = LocalDate.of(year, 1, 1);
        PriceRule rule = priceRuleService.ruleFor(seasonStart);

        // 잠금 순서는 정산·주문과 같게 멤버 → 구단. 개막가 행을 넣으면 구단 FK 확인이 tb_teams 행에 공유 잠금을 건다.
        int members = memberRepository.resetAllCash(rule.getInitialCash());
        int holdings = holdingRepository.deleteAllHoldings();
        if (!priceRepository.existsBySeasonYearAndGameIdIsNull(year)) {
            for (Team team : teamRepository.findAllByOrderBySortOrderAsc()) {
                priceRepository.save(TeamPrice.opening(team.getId(), year, seasonStart, properties.openingPrice(), now));
            }
        }
        season.markReset(members, now);
        log.info("시즌 초기화: {} 시즌, 멤버 {}명 자금 {}P, 보유 {}행 삭제, 개막가 {}P",
                year, members, rule.getInitialCash(), holdings, properties.openingPrice());
        return Optional.of(new Result(year, members, holdings));
    }
}
