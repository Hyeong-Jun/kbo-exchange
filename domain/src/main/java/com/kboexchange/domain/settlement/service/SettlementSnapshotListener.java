package com.kboexchange.domain.settlement.service;

import com.kboexchange.domain.league.service.RankSnapshotService;
import com.kboexchange.domain.settlement.domain.GameCanceled;
import com.kboexchange.domain.settlement.domain.GameSettled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.time.LocalDate;

/**
 * 정산·취소가 커밋된 뒤 그날 경기가 다 끝났으면 순위 스냅샷을 찍는다(docs/api/settlement.md '정산 흐름' 5).
 * 정산 결과 푸시는 발송 방법이 정해지면 여기처럼 {@link GameSettled} 를 받아 붙인다.
 * 스냅샷이 실패해도 정산은 이미 커밋됐다. 로그만 남기고, 정산 배치가 다음 주기에 빠진 날짜를 채운다.
 */
@Component
public class SettlementSnapshotListener {

    private static final Logger log = LoggerFactory.getLogger(SettlementSnapshotListener.class);

    private final RankSnapshotService snapshotService;
    private final Clock clock;

    public SettlementSnapshotListener(RankSnapshotService snapshotService, Clock clock) {
        this.snapshotService = snapshotService;
        this.clock = clock;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onSettled(GameSettled event) {
        snapshot(event.gameId(), event.kstDate());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCanceled(GameCanceled event) {
        snapshot(event.gameId(), event.kstDate());
    }

    private void snapshot(Long gameId, LocalDate kstDate) {
        try {
            snapshotService.snapshotIfDayComplete(kstDate, clock.instant());
        } catch (RuntimeException e) {
            log.error("순위 스냅샷 실패, 정산 배치가 다음 주기에 채운다: gameId={}, kstDate={}", gameId, kstDate, e);
        }
    }
}
