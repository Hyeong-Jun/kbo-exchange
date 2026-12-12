package com.kboexchange.batch.collector;

import com.kboexchange.batch.collector.port.GameResultSource;
import com.kboexchange.batch.collector.port.SourceGame;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** 테스트용 출처 어댑터(app.collector.source=fake). 테스트가 넣어 둔 경기를 그대로 돌려준다. 기간은 보지 않는다. */
@Component
@ConditionalOnProperty(name = "app.collector.source", havingValue = "fake")
public class FakeGameResultSource implements GameResultSource {

    public static final String NAME = "fake";

    private final List<SourceGame> games = new ArrayList<>();
    private int fetchCount;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public synchronized List<SourceGame> fetch(LocalDate fromKst, LocalDate toKst) {
        fetchCount++;
        return List.copyOf(games);
    }

    /** 지금까지 fetch 가 불린 횟수(컨텍스트가 테스트끼리 공유되므로 차이로 본다). */
    public synchronized int fetchCount() {
        return fetchCount;
    }

    public synchronized void set(SourceGame... next) {
        games.clear();
        games.addAll(List.of(next));
    }
}
