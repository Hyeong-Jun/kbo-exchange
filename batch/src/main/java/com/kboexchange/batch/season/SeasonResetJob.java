package com.kboexchange.batch.season;

import com.kboexchange.domain.season.service.SeasonResetService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * 1월 1일 시즌 초기화. 매시 5분(KST)에 확인해, 올해 초기화가 아직이면 한다(서버가 자정에 꺼져 있었어도 켜지면 따라잡는다).
 * 해마다 한 번만 바뀌는 것은 {@link SeasonResetService}가 tb_seasons.reset_at 으로 지킨다.
 */
@Component
public class SeasonResetJob {

    private final SeasonResetService resetService;
    private final Clock clock;

    public SeasonResetJob(SeasonResetService resetService, Clock clock) {
        this.resetService = resetService;
        this.clock = clock;
    }

    @Scheduled(cron = "0 5 * * * *", zone = "Asia/Seoul")
    public void run() {
        resetService.resetIfNeeded(clock.instant());
    }
}
