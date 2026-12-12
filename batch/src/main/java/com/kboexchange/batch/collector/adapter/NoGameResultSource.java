package com.kboexchange.batch.collector.adapter;

import com.kboexchange.batch.collector.port.GameResultSource;
import com.kboexchange.batch.collector.port.SourceGame;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.List;

/**
 * 출처 없음(app.collector.source=none, 기본). 늘 빈 목록을 준다. API-Sports 는 {@link ApiSportsGameResultSource}(source=api-sports).
 * 이때 경기 결과는 운영자 수동 입력(POST /api/admin/games/{gameId}/result)으로만 들어온다.
 */
@Component
@ConditionalOnProperty(name = "app.collector.source", havingValue = "none", matchIfMissing = true)
public class NoGameResultSource implements GameResultSource {

    private static final Logger log = LoggerFactory.getLogger(NoGameResultSource.class);

    public NoGameResultSource() {
        log.info("경기 결과 출처 없음(app.collector.source=none). 수집기는 아무것도 가져오지 않는다");
    }

    @Override
    public String name() {
        return "none";
    }

    @Override
    public List<SourceGame> fetch(LocalDate fromKst, LocalDate toKst) {
        return List.of();
    }
}
