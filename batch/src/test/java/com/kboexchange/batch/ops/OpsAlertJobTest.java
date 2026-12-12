package com.kboexchange.batch.ops;

import com.kboexchange.batch.support.TestGames;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.ops.service.OpsAlertService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 정산 지연 알림(docs/api/settlement.md '정산 지연 알림', 완료 기준 '경기 종료 31분 뒤 지연 알림이 웹훅으로 1번만 간다')을
 * JDK 내장 HTTP 서버를 모의 웹훅으로 두고 확인한다.
 */
@SpringBootTest
@ActiveProfiles("test")
class OpsAlertJobTest {

    private static final long LG = 1;
    private static final long OB = 2;
    private static final long SSG = 3;
    private static final long KT = 4;
    private static final long SS = 5;
    private static final long NC = 6;
    private static final long LT = 7;
    private static final long HH = 8;
    private static final OpsAlertProperties NO_WEBHOOK = new OpsAlertProperties("", Duration.ofHours(6));

    private static final List<String> RECEIVED = new CopyOnWriteArrayList<>();
    private static final AtomicInteger RESPONSE_STATUS = new AtomicInteger(200);
    private static final HttpServer WEBHOOK = startWebhook();

    private static HttpServer startWebhook() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/hook", exchange -> {
                RECEIVED.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)
                        + " | " + exchange.getRequestHeaders().getFirst("Content-Type"));
                exchange.sendResponseHeaders(RESPONSE_STATUS.get(), -1);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @DynamicPropertySource
    static void webhookUrl(DynamicPropertyRegistry registry) {
        registry.add("app.ops-alert.webhook-url",
                () -> "http://127.0.0.1:" + WEBHOOK.getAddress().getPort() + "/hook");
    }

    @AfterAll
    static void stopWebhook() {
        WEBHOOK.stop(0);
    }

    @Autowired
    private OpsAlertJob job;
    @Autowired
    private OpsAlertService alertService;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;

    private TestGames games;

    @BeforeEach
    void setUp() {
        games = new TestGames(jdbc);
        RECEIVED.clear();
        RESPONSE_STATUS.set(200);
    }

    @AfterEach
    void cleanUp() {
        games.cleanUp();
    }

    private long finishedAgo(long home, long away, Duration ago) {
        Instant now = clock.instant();
        Instant finalAt = now.minus(ago);
        return games.finalUnsettled(KoreaTime.dateOf(finalAt), finalAt.minus(Duration.ofHours(3)), home, away, 5, 4,
                finalAt);
    }

    private Map<String, Object> alertOf(long gameId) {
        return jdbc.sql("SELECT * FROM tb_ops_alerts WHERE game_id = :g").param("g", gameId).query().singleRow();
    }

    @Test
    @DisplayName("종료 31분 뒤 미정산 경기는 웹훅으로 1번만 알린다. 29분째인 경기는 아직 알리지 않는다")
    void delayedAlertOnce() {
        long delayed = finishedAgo(LG, OB, Duration.ofMinutes(31));
        long recent = finishedAgo(SSG, KT, Duration.ofMinutes(29));

        job.run();
        job.run();

        assertThat(RECEIVED).hasSize(1);
        String request = RECEIVED.get(0);
        assertThat(request).startsWith("{\"text\":\"[정산 지연] ")
                .contains("LG vs 두산(경기 " + delayed + ")")
                .contains("분째 미정산")
                .contains("POST /api/admin/games/" + delayed + "/result")
                .contains("application/json");
        Map<String, Object> alert = alertOf(delayed);
        assertThat(alert).containsEntry("alert_type", "SETTLEMENT_DELAYED")
                .containsEntry("dedup_key", "SETTLEMENT_DELAYED:" + delayed)
                .containsEntry("channel", "WEBHOOK")
                .containsEntry("attempts", 1);
        assertThat(alert.get("sent_at")).isNotNull();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_ops_alerts WHERE game_id = :g").param("g", recent)
                .query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("웹훅이 실패하면 다음 확인에서 다시 보내고 3번에서 멈춘다. 실패 이유에 웹훅 주소를 남기지 않는다")
    void retriesUpToThreeTimes() {
        RESPONSE_STATUS.set(500);
        long delayed = finishedAgo(LG, OB, Duration.ofMinutes(45));

        job.run();
        Map<String, Object> afterFirst = alertOf(delayed);
        assertThat(afterFirst.get("sent_at")).isNull();
        assertThat(afterFirst).containsEntry("attempts", 1).containsEntry("last_error", "HTTP 500");

        job.run();
        job.run();
        job.run();

        assertThat(RECEIVED).hasSize(3);
        Map<String, Object> last = alertOf(delayed);
        assertThat(last).containsEntry("attempts", 3);
        assertThat(last.get("sent_at")).isNull();
        assertThat((String) last.get("last_error")).doesNotContain("127.0.0.1").doesNotContain("/hook");
    }

    @Test
    @DisplayName("웹훅 주소가 없으면 로그로만 남기고 channel=LOG 로 보낸 것으로 친다")
    void logOnlyWithoutWebhook() {
        long delayed = finishedAgo(LG, OB, Duration.ofMinutes(31));
        OpsAlertJob withoutWebhook = new OpsAlertJob(alertService, new OpsWebhookClient(NO_WEBHOOK), NO_WEBHOOK,
                clock);

        withoutWebhook.run();

        assertThat(RECEIVED).isEmpty();
        Map<String, Object> alert = alertOf(delayed);
        assertThat(alert).containsEntry("channel", "LOG");
        assertThat(alert.get("sent_at")).isNotNull();
    }

    private long startedAgo(long home, long away, GameStatus status, Duration ago) {
        Instant startsAt = clock.instant().minus(ago);
        return games.game(KoreaTime.dateOf(startsAt), startsAt, home, away, status, null, null, null, null);
    }

    private long alertCount(long gameId) {
        return jdbc.sql("SELECT COUNT(*) FROM tb_ops_alerts WHERE game_id = :g").param("g", gameId)
                .query(Long.class).single();
    }

    @Test
    @DisplayName("시작 6시간이 지나도 종료·취소되지 않은 경기(예정·진행·중단)는 경기마다 1번만 알린다")
    void unfinishedAlertOnce() {
        long inProgress = startedAgo(LG, OB, GameStatus.IN_PROGRESS, Duration.ofHours(6).plusMinutes(1));
        long scheduled = startedAgo(SSG, KT, GameStatus.SCHEDULED, Duration.ofHours(6).plusMinutes(5));
        long suspended = startedAgo(SS, NC, GameStatus.SUSPENDED, Duration.ofHours(7));

        job.run();
        job.run();

        assertThat(RECEIVED).hasSize(3);
        assertThat(RECEIVED).anySatisfy(request -> assertThat(request)
                .startsWith("{\"text\":\"[경기 미종료] ")
                .contains("LG vs 두산(경기 " + inProgress + ")")
                .contains("KST 시작, 6시간째 종료·취소되지 않음(상태 IN_PROGRESS)")
                .contains("출처 수집을 확인하고")
                .contains("POST /api/admin/games/" + inProgress + "/result"));
        assertThat(RECEIVED).anySatisfy(request -> assertThat(request).contains("(상태 SCHEDULED)"));
        assertThat(RECEIVED).anySatisfy(request -> assertThat(request).contains("7시간째").contains("(상태 SUSPENDED)"));
        for (long gameId : List.of(inProgress, scheduled, suspended)) {
            assertThat(alertOf(gameId)).containsEntry("alert_type", "GAME_UNFINISHED")
                    .containsEntry("dedup_key", "GAME_UNFINISHED:" + gameId)
                    .containsEntry("channel", "WEBHOOK");
        }
    }

    @Test
    @DisplayName("시작 5시간 59분, 종료·취소·정산된 경기, 재개 일정이 미래인 중단 경기는 미종료 알림을 보내지 않는다")
    void noUnfinishedAlert() {
        Instant now = clock.instant();
        Instant longAgo = now.minus(Duration.ofHours(8));
        long recent = startedAgo(LG, OB, GameStatus.IN_PROGRESS, Duration.ofHours(5).plusMinutes(59));
        long canceled = startedAgo(SSG, KT, GameStatus.CANCELED, Duration.ofHours(8));
        long settled = games.game(KoreaTime.dateOf(longAgo), longAgo, SS, NC, GameStatus.FINAL, 3, 2,
                longAgo.plus(Duration.ofHours(3)), longAgo.plus(Duration.ofHours(3)));
        Instant resumesAt = now.plus(Duration.ofHours(20));
        long resumeLater = games.game(KoreaTime.dateOf(resumesAt), resumesAt, LT, HH, GameStatus.SUSPENDED, 1, 0,
                null, null);

        job.run();

        assertThat(RECEIVED).isEmpty();
        for (long gameId : List.of(recent, canceled, settled, resumeLater)) {
            assertThat(alertCount(gameId)).isZero();
        }
    }
}
