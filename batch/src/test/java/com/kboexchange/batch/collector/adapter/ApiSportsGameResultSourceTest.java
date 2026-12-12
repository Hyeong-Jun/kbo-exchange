package com.kboexchange.batch.collector.adapter;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import com.kboexchange.batch.collector.port.GameResultSource;
import com.kboexchange.batch.collector.port.SourceGame;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.PostseasonRound;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * API-Sports 어댑터를 JDK 내장 HTTP 서버로 확인한다. 실제 API-Sports 서버는 부르지 않는다.
 * 응답은 API-Sports 응답 모양을 따른 지어낸 값(src/test/resources/apisports)이다. 키도 가짜다.
 */
class ApiSportsGameResultSourceTest {

    private static final String KEY = "fake-apisports-key-9c1e";

    /** 요청 하나: 쿼리 파라미터와 키 헤더. */
    private record Request(Map<String, String> query, String key) {
    }

    private static final List<Request> REQUESTS = new CopyOnWriteArrayList<>();
    /** "date=2025-05-03" 또는 "season=2025" → 응답 본문. 없으면 빈 응답. */
    private static final Map<String, String> BODIES = new ConcurrentHashMap<>();
    private static volatile int status = 200;
    private static volatile String remaining = "7400";
    private static HttpServer server;

    @BeforeAll
    static void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/games", exchange -> {
            Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
            REQUESTS.add(new Request(query, exchange.getRequestHeaders().getFirst("x-apisports-key")));
            String lookup = query.containsKey("date") ? "date=" + query.get("date") : "season=" + query.get("season");
            byte[] body = BODIES.getOrDefault(lookup, empty()).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.getResponseHeaders().add("x-ratelimit-requests-remaining", remaining);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @BeforeEach
    void reset() {
        REQUESTS.clear();
        BODIES.clear();
        status = 200;
        remaining = "7400";
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> query = new LinkedHashMap<>();
        if (rawQuery == null) {
            return query;
        }
        for (String pair : rawQuery.split("&")) {
            String[] kv = pair.split("=", 2);
            query.put(URLDecoder.decode(kv[0], StandardCharsets.UTF_8),
                    kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
        }
        return query;
    }

    private static String empty() {
        return "{\"get\":\"games\",\"parameters\":{},\"errors\":[],\"results\":0,\"response\":[]}";
    }

    private static String fixture(String name) {
        try (InputStream in = ApiSportsGameResultSourceTest.class.getResourceAsStream("/apisports/" + name)) {
            if (in == null) {
                throw new IllegalStateException("테스트 응답 없음: " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static ApiSportsProperties properties() {
        return new ApiSportsProperties(KEY, URI.create("http://127.0.0.1:" + server.getAddress().getPort()), 5,
                ZoneId.of("Asia/Seoul"));
    }

    private static ApiSportsGameResultSource source() {
        return new ApiSportsGameResultSource(properties());
    }

    private static Map<String, SourceGame> byId(List<SourceGame> games) {
        return games.stream().collect(Collectors.toMap(SourceGame::sourceGameId, Function.identity()));
    }

    @Test
    @DisplayName("상태 코드를 바꾼다: NS 예정, IN5·INTR 진행, FT·점수 있는 AWD 종료, 점수 없는 POST·CANC·ABD 취소. 점수 없는 AWD 와 모르는 코드는 건너뛴다")
    void mapsStatuses() {
        BODIES.put("date=2025-05-03", fixture("date-2025-05-03.json"));

        Map<String, SourceGame> games = byId(source().fetch(LocalDate.of(2025, 5, 3), LocalDate.of(2025, 5, 3)));

        assertThat(games).hasSize(11).doesNotContainKeys("5011", "5012");
        SourceGame scheduled = games.get("5001");
        assertThat(scheduled.status()).isEqualTo(GameStatus.SCHEDULED);
        assertThat(scheduled.gameType()).isEqualTo(SourceGame.Type.REGULAR);
        assertThat(scheduled.postseasonRound()).isNull();
        assertThat(scheduled.homeTeamCode()).isEqualTo("LG");
        assertThat(scheduled.awayTeamCode()).isEqualTo("OB");
        assertThat(scheduled.startsAt()).isEqualTo(Instant.parse("2025-05-03T09:30:00Z"));
        assertThat(scheduled.homeScore()).isNull();
        assertThat(scheduled.awayScore()).isNull();

        assertThat(games.get("5002").status()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(games.get("5002").homeScore()).isEqualTo(3);
        assertThat(games.get("5007").status()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(games.get("5003").status()).isEqualTo(GameStatus.FINAL);
        assertThat(games.get("5003").homeScore()).isEqualTo(5);
        assertThat(games.get("5003").awayScore()).isEqualTo(4);
        assertThat(games.get("5010").status()).isEqualTo(GameStatus.FINAL);
        assertThat(games.get("5010").homeScore()).isEqualTo(9);
        assertThat(List.of(games.get("5006").status(), games.get("5008").status(), games.get("5009").status()))
                .containsOnly(GameStatus.CANCELED);
        assertThat(games.get("5003").homeTeamCode()).isEqualTo("SS");
        assertThat(games.get("5003").awayTeamCode()).isEqualTo("NC");
        assertThat(games.get("5006").homeTeamCode()).isEqualTo("KIA");
        assertThat(games.get("5006").awayTeamCode()).isEqualTo("WO");
    }

    @Test
    @DisplayName("POST(연기)는 점수가 있으면(시작한 뒤 연기) 중단, 없으면 취소. CANC·ABD 는 점수가 있어도 취소(노게임)")
    void postponedAfterStartIsSuspended() {
        assertThat(ApiSportsGameResultSource.status("POST", 1, 0)).isEqualTo(GameStatus.SUSPENDED);
        assertThat(ApiSportsGameResultSource.status("POST", 0, null)).isEqualTo(GameStatus.SUSPENDED);
        assertThat(ApiSportsGameResultSource.status("POST", null, null)).isEqualTo(GameStatus.CANCELED);
        assertThat(ApiSportsGameResultSource.status("ABD", 1, 0)).isEqualTo(GameStatus.CANCELED);
        assertThat(ApiSportsGameResultSource.status("CANC", null, null)).isEqualTo(GameStatus.CANCELED);
    }

    @Test
    @DisplayName("올스타(Dream·Nanum)처럼 매핑 안 되는 구단은 API-SPORTS:{id} 로 넘겨 수집기가 저장하지 않게 한다")
    void unmappedTeamsPassThroughAsUnknownCodes() {
        BODIES.put("date=2025-05-03", fixture("date-2025-05-03.json"));

        SourceGame allStar = byId(source().fetch(LocalDate.of(2025, 5, 3), LocalDate.of(2025, 5, 3))).get("5013");

        assertThat(allStar.homeTeamCode()).isEqualTo("API-SPORTS:390");
        assertThat(allStar.awayTeamCode()).isEqualTo("API-SPORTS:391");
        assertThat(ApiSportsGameResultSource.TEAM_CODES.values())
                .containsExactlyInAnyOrder("LG", "OB", "SSG", "KT", "SS", "NC", "LT", "HH", "KIA", "WO");
    }

    @Test
    @DisplayName("더블헤더는 (KST 경기일, 두 구단)이 같은 경기를 시작 시각 순으로 1, 2. ID 순서(5004 < 5005)와 다르다. 나머지는 0")
    void doubleHeaderNumbersFollowStartTime() {
        BODIES.put("date=2025-05-03", fixture("date-2025-05-03.json"));

        List<SourceGame> list = source().fetch(LocalDate.of(2025, 5, 3), LocalDate.of(2025, 5, 3));
        Map<String, SourceGame> games = byId(list);

        assertThat(games.get("5005").doubleHeaderNo()).as("14:00 시작").isEqualTo(1);
        assertThat(games.get("5004").doubleHeaderNo()).as("18:00 시작").isEqualTo(2);
        assertThat(list.stream().filter(g -> !g.sourceGameId().equals("5004") && !g.sourceGameId().equals("5005"))
                .map(SourceGame::doubleHeaderNo)).containsOnly(0);
        assertThat(list).isSortedAccordingTo((a, b) -> a.startsAt().compareTo(b.startsAt()));
    }

    @Test
    @DisplayName("week 로 포스트시즌 라운드를 정한다. null 은 정규시즌, 모르는 값은 라운드 없는 포스트시즌")
    void mapsPostseasonWeeks() {
        BODIES.put("date=2025-10-20", fixture("date-2025-10-20.json"));

        Map<String, SourceGame> games = byId(source().fetch(LocalDate.of(2025, 10, 20), LocalDate.of(2025, 10, 20)));

        assertThat(games.get("6001").gameType()).isEqualTo(SourceGame.Type.POSTSEASON);
        assertThat(games.get("6001").postseasonRound()).isEqualTo(PostseasonRound.SEMI_PLAYOFF);
        assertThat(games.get("6002").postseasonRound()).isEqualTo(PostseasonRound.PLAYOFF);
        assertThat(games.get("6003").postseasonRound()).isEqualTo(PostseasonRound.KOREAN_SERIES);
        assertThat(games.get("6004").gameType()).isEqualTo(SourceGame.Type.POSTSEASON);
        assertThat(games.get("6004").postseasonRound()).isNull();
    }

    @Test
    @DisplayName("4일 이하는 날짜마다 1번 부르고, 키는 x-apisports-key 헤더로 보낸다. 쿼리는 league·season·date·timezone")
    void shortRangeCallsEachDateWithKeyHeader() {
        source().fetch(LocalDate.of(2025, 5, 3), LocalDate.of(2025, 5, 6));

        assertThat(REQUESTS).hasSize(4);
        assertThat(REQUESTS).extracting(Request::key).containsOnly(KEY);
        assertThat(REQUESTS).extracting(r -> r.query().get("date"))
                .containsExactly("2025-05-03", "2025-05-04", "2025-05-05", "2025-05-06");
        assertThat(REQUESTS.get(0).query()).containsEntry("league", "5").containsEntry("season", "2025")
                .containsEntry("timezone", "Asia/Seoul");
    }

    @Test
    @DisplayName("4일을 넘으면 시즌(date 없이) 1번만 부르고 기간(KST 경기일)으로 거른다")
    void longRangeCallsSeasonOnce() {
        BODIES.put("season=2025", fixture("season-2025.json"));

        List<SourceGame> games = source().fetch(LocalDate.of(2025, 5, 1), LocalDate.of(2025, 5, 10));

        assertThat(REQUESTS).hasSize(1);
        assertThat(REQUESTS.get(0).query()).containsEntry("season", "2025").doesNotContainKey("date");
        assertThat(games).extracting(SourceGame::sourceGameId).containsExactly("7002", "7003");
    }

    @Test
    @DisplayName("기간이 두 시즌에 걸치면 시즌마다 1번씩 부른다")
    void rangeAcrossSeasonsCallsEachSeason() {
        BODIES.put("season=2025", fixture("season-2025.json"));
        BODIES.put("season=2026", fixture("season-2026.json"));

        List<SourceGame> games = source().fetch(LocalDate.of(2025, 12, 29), LocalDate.of(2026, 1, 3));

        assertThat(REQUESTS).extracting(r -> r.query().get("season")).containsExactly("2025", "2026");
        assertThat(games).extracting(SourceGame::sourceGameId).containsExactly("7005", "8001");
    }

    @Test
    @DisplayName("응답 errors 가 객체면(예: 무료 플랜 시즌 제한) 예외. 빈 배열이면 정상")
    void errorsObjectThrows() {
        BODIES.put("date=2026-04-05", """
                {"get":"games","parameters":{"league":"5","season":"2026"},
                 "errors":{"plan":"Free plans do not have access to this season, try from 2022 to 2024."},
                 "results":0,"paging":{"current":1,"total":1},"response":[]}""");

        assertThatThrownBy(() -> source().fetch(LocalDate.of(2026, 4, 5), LocalDate.of(2026, 4, 5)))
                .isInstanceOf(ApiSportsException.class)
                .hasMessageContaining("Free plans do not have access to this season")
                .hasMessageContaining("season=2026");
        assertThat(source().fetch(LocalDate.of(2026, 4, 6), LocalDate.of(2026, 4, 6))).isEmpty();
    }

    @Test
    @DisplayName("HTTP 오류는 상태 코드만 담은 예외가 된다")
    void httpErrorThrows() {
        status = 500;

        assertThatThrownBy(() -> source().fetch(LocalDate.of(2025, 5, 3), LocalDate.of(2025, 5, 3)))
                .isInstanceOf(ApiSportsException.class)
                .hasMessageContaining("HTTP 500")
                .hasNoCause();
    }

    @Test
    @DisplayName("키는 로그·예외 메시지·설정 toString 어디에도 남지 않는다. 남은 호출이 20번 미만이면 WARN")
    void keyNeverAppearsInLogs() {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        Level before = root.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        root.setLevel(Level.DEBUG);
        try {
            remaining = "5";
            BODIES.put("date=2025-05-03", fixture("date-2025-05-03.json"));
            ApiSportsGameResultSource source = source();
            source.fetch(LocalDate.of(2025, 5, 3), LocalDate.of(2025, 5, 3));

            BODIES.put("date=2025-05-04", "{\"errors\":{\"token\":\"Invalid key " + KEY + "\"},\"response\":[]}");
            assertThatThrownBy(() -> source.fetch(LocalDate.of(2025, 5, 4), LocalDate.of(2025, 5, 4)))
                    .isInstanceOf(ApiSportsException.class)
                    .hasMessageContaining("Invalid key ****")
                    .hasMessageNotContaining(KEY);
            status = 401;
            assertThatThrownBy(() -> source.fetch(LocalDate.of(2025, 5, 5), LocalDate.of(2025, 5, 5)))
                    .hasMessageNotContaining(KEY);
        } finally {
            root.detachAppender(appender);
            root.setLevel(before);
        }

        assertThat(appender.list).isNotEmpty();
        assertThat(appender.list).allSatisfy(event -> {
            assertThat(event.getFormattedMessage()).doesNotContain(KEY);
            assertThat(Arrays.toString(event.getArgumentArray())).doesNotContain(KEY);
            for (IThrowableProxy t = event.getThrowableProxy(); t != null; t = t.getCause()) {
                assertThat(String.valueOf(t.getMessage())).doesNotContain(KEY);
            }
        });
        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).contains("남은 호출이 5번");
        });
        assertThat(properties().toString()).doesNotContain(KEY).contains("key=****");
    }

    // --- 설정과 기동 ---

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ApiSportsProperties.class)
    @Import({NoGameResultSource.class, ApiSportsGameResultSource.class})
    static class SourceConfig {
    }

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(SourceConfig.class);

    @Test
    @DisplayName("기본(source 없음)은 출처 없음 어댑터만 등록된다")
    void defaultIsNoSource() {
        contextRunner.run(context -> {
            assertThat(context).hasSingleBean(GameResultSource.class);
            assertThat(context).hasSingleBean(NoGameResultSource.class);
        });
    }

    @Test
    @DisplayName("source=api-sports 이고 키가 있으면 API-Sports 어댑터만 등록되고 기본 설정값이 채워진다")
    void apiSportsWhenEnabled() {
        contextRunner.withPropertyValues("app.collector.source=api-sports", "app.collector.api-sports.key=" + KEY)
                .run(context -> {
                    assertThat(context).hasSingleBean(GameResultSource.class);
                    assertThat(context).hasSingleBean(ApiSportsGameResultSource.class);
                    ApiSportsProperties bound = context.getBean(ApiSportsProperties.class);
                    assertThat(bound.baseUrl()).isEqualTo(URI.create("https://v1.baseball.api-sports.io"));
                    assertThat(bound.leagueId()).isEqualTo(5);
                    assertThat(bound.timezone()).isEqualTo(ZoneId.of("Asia/Seoul"));
                    assertThat(context.getBean(GameResultSource.class).name()).isEqualTo("api-sports");
                });
    }

    @Test
    @DisplayName("source=api-sports 인데 키가 비어 있으면 기동이 실패하고 이유를 알려 준다")
    void blankKeyFailsStartup() {
        contextRunner.withPropertyValues("app.collector.source=api-sports", "app.collector.api-sports.key=")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).rootCause()
                            .isInstanceOf(IllegalStateException.class)
                            .hasMessageContaining("API_SPORTS_KEY");
                });
    }
}
