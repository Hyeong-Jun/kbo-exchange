package com.kboexchange.batch.collector.adapter;

import com.kboexchange.batch.collector.port.GameResultSource;
import com.kboexchange.batch.collector.port.SourceGame;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.market.domain.GameStatus;
import com.kboexchange.domain.market.domain.PostseasonRound;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API-Sports(야구) 출처 어댑터(docs/api/settlement.md '경기 결과 수집 포트'). app.collector.source=api-sports 일 때만 빈이 된다.
 *
 * <ul>
 *   <li>호출: GET {baseUrl}/games?league=5&amp;season=Y&amp;date=YYYY-MM-DD&amp;timezone=Asia/Seoul, 키는 헤더 x-apisports-key.
 *       기간이 {@value #MAX_DAILY_CALL_DAYS}일 이하면 날짜마다 1번, 더 길면 시즌(date 없이)마다 1번 받아 기간으로 거른다.</li>
 *   <li>응답 errors 가 비어 있지 않으면 예외. errors 는 비었을 때 [] 배열, 오류일 때 {"plan": "..."} 같은 객체다.</li>
 *   <li>구단은 API-Sports 구단 ID 를 tb_teams.code 로 바꾼다. 모르는 구단(올스타 Dream·Nanum 등)은 "API-SPORTS:390" 처럼
 *       매핑 안 된 코드로 넘겨 수집기가 저장하지 않게 한다.</li>
 *   <li>더블헤더 순번은 받은 묶음 안에서 (KST 경기일, 두 구단)이 둘 이상이면 시작 시각 순으로 1, 2, 아니면 0.
 *       API-Sports 경기 ID 순서는 시작 시각 순서와 다르다.</li>
 * </ul>
 *
 * <p>API 키는 비밀값이다. 로그·예외 메시지·toString 어디에도 남기지 않는다. 실패 예외에는 원인 예외를 붙이지 않고
 * HTTP 상태나 예외 종류만 적는다. 응답 errors 문구는 키를 가린 뒤 적는다.
 */
@Component
@ConditionalOnProperty(name = "app.collector.source", havingValue = ApiSportsGameResultSource.NAME)
public class ApiSportsGameResultSource implements GameResultSource {

    public static final String NAME = "api-sports";

    static final String KEY_HEADER = "x-apisports-key";
    static final String REMAINING_HEADER = "x-ratelimit-requests-remaining";
    /** 이 일수 이하면 날짜마다, 넘으면 시즌마다 부른다. 5분마다 어제·오늘(2일)은 날짜로, 60일 일정은 시즌으로. */
    static final int MAX_DAILY_CALL_DAYS = 4;
    /** 남은 호출이 이보다 적으면 WARN. */
    static final int LOW_REMAINING = 20;
    /** 매핑 안 된 구단 코드 앞에 붙인다. tb_teams.code 에 없는 값이라 수집기가 저장하지 않는다. */
    static final String UNMAPPED_TEAM_PREFIX = "API-SPORTS:";

    /** API-Sports 구단 ID → tb_teams.code. */
    static final Map<Long, String> TEAM_CODES = Map.of(
            93L, "LG",
            88L, "OB",
            647L, "SSG",
            91L, "KT",
            97L, "SS",
            95L, "NC",
            94L, "LT",
            89L, "HH",
            90L, "KIA",
            92L, "WO");

    private static final Logger log = LoggerFactory.getLogger(ApiSportsGameResultSource.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(20);
    private static final int MAX_ERROR_TEXT = 300;
    private static final String MASK = "****";

    private final ApiSportsProperties properties;
    private final RestClient restClient;
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    public ApiSportsGameResultSource(ApiSportsProperties properties) {
        if (!properties.hasKey()) {
            throw new IllegalStateException("app.collector.source=api-sports 인데 API-Sports 키가 비어 있습니다. "
                    + "환경 변수 API_SPORTS_KEY 를 넣거나 app.collector.source 를 none 으로 두세요");
        }
        this.properties = properties;
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build());
        requestFactory.setReadTimeout(READ_TIMEOUT);
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
        log.info("경기 결과 출처 API-Sports(리그 {}, 시간대 {})", properties.leagueId(), properties.timezone());
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<SourceGame> fetch(LocalDate fromKst, LocalDate toKst) {
        if (toKst.isBefore(fromKst)) {
            return List.of();
        }
        Map<Long, Mapped> received = new LinkedHashMap<>();
        long days = ChronoUnit.DAYS.between(fromKst, toKst) + 1;
        if (days <= MAX_DAILY_CALL_DAYS) {
            for (LocalDate date = fromKst; !date.isAfter(toKst); date = date.plusDays(1)) {
                addAll(call(date.getYear(), date), received);
            }
        } else {
            for (int season = fromKst.getYear(); season <= toKst.getYear(); season++) {
                addAll(call(season, null), received);
            }
        }
        return numberDoubleHeaders(new ArrayList<>(received.values())).stream()
                .filter(game -> {
                    LocalDate date = KoreaTime.dateOf(game.startsAt());
                    return !date.isBefore(fromKst) && !date.isAfter(toKst);
                })
                .toList();
    }

    /** 한 번 부르고 response 배열을 돌려준다. date 가 null 이면 시즌 전체. */
    private JsonNode call(int season, LocalDate date) {
        UriComponentsBuilder builder = UriComponentsBuilder.fromUri(properties.baseUrl())
                .path("/games")
                .queryParam("league", properties.leagueId())
                .queryParam("season", season);
        if (date != null) {
            builder.queryParam("date", date);
        }
        URI uri = builder.queryParam("timezone", properties.timezone().getId()).encode().build().toUri();
        log.debug("API-Sports 호출: league={}, season={}, date={}", properties.leagueId(), season, date);

        ResponseEntity<byte[]> response;
        try {
            response = restClient.get()
                    .uri(uri)
                    .header(KEY_HEADER, properties.key())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .toEntity(byte[].class);
        } catch (RestClientResponseException e) {
            throw failure(season, date, "HTTP " + e.getStatusCode().value());
        } catch (RestClientException e) {
            String cause = e.getCause() == null ? "" : "/" + e.getCause().getClass().getSimpleName();
            throw failure(season, date, e.getClass().getSimpleName() + cause);
        }
        logRemaining(response.getHeaders().getFirst(REMAINING_HEADER));

        JsonNode root;
        try {
            byte[] body = response.getBody();
            root = jsonMapper.readTree(body == null ? new byte[0] : body);
        } catch (JacksonException e) {
            throw failure(season, date, "응답을 읽을 수 없음(" + e.getClass().getSimpleName() + ")");
        }
        JsonNode errors = root.path("errors");
        if (hasErrors(errors)) {
            throw failure(season, date, "응답 errors " + mask(errors.toString()));
        }
        JsonNode games = root.path("response");
        if (!games.isArray()) {
            throw failure(season, date, "응답에 response 배열이 없음");
        }
        return games;
    }

    private ApiSportsException failure(int season, LocalDate date, String reason) {
        String message = "API-Sports 호출 실패(season=" + season + ", date=" + (date == null ? "전체" : date) + "): "
                + reason;
        log.warn("{}", message);
        return new ApiSportsException(message);
    }

    /** errors 는 비었을 때 [], 오류일 때 객체. 둘 다 아닌 모양(문자열 등)은 비어 있지 않으면 오류로 본다. */
    static boolean hasErrors(JsonNode errors) {
        if (errors == null || errors.isMissingNode() || errors.isNull()) {
            return false;
        }
        if (errors.isArray() || errors.isObject()) {
            return !errors.isEmpty();
        }
        return !(errors.isString() && errors.stringValue().isBlank());
    }

    private String mask(String text) {
        String masked = text.replace(properties.key(), MASK);
        return masked.length() > MAX_ERROR_TEXT ? masked.substring(0, MAX_ERROR_TEXT) : masked;
    }

    private void logRemaining(String header) {
        if (header == null) {
            return;
        }
        try {
            int remaining = Integer.parseInt(header.trim());
            log.debug("API-Sports 남은 호출 {}번", remaining);
            if (remaining < LOW_REMAINING) {
                log.warn("API-Sports 남은 호출이 {}번입니다. 구독 한도를 확인하세요", remaining);
            }
        } catch (NumberFormatException e) {
            log.debug("API-Sports 남은 호출 헤더를 읽을 수 없음");
        }
    }

    private void addAll(JsonNode games, Map<Long, Mapped> received) {
        for (JsonNode node : games) {
            Mapped mapped = map(node);
            if (mapped != null) {
                received.put(mapped.id(), mapped);
            }
        }
    }

    /** 경기 하나를 바꾼다. 건너뛸 경기면 null(이유는 WARN). */
    private Mapped map(JsonNode node) {
        Long id = integral(node.path("id"));
        if (id == null) {
            log.warn("API-Sports 경기에 id 가 없어 건너뜀");
            return null;
        }
        Instant startsAt = startsAt(node);
        if (startsAt == null) {
            log.warn("API-Sports 경기 {}에 시작 시각이 없어 건너뜀", id);
            return null;
        }
        Long homeId = integral(node.path("teams").path("home").path("id"));
        Long awayId = integral(node.path("teams").path("away").path("id"));
        if (homeId == null || awayId == null) {
            log.warn("API-Sports 경기 {}에 구단 ID 가 없어 건너뜀", id);
            return null;
        }
        Integer homeScore = score(node, "home");
        Integer awayScore = score(node, "away");
        String statusCode = text(node.path("status").path("short"));
        GameStatus status = status(statusCode, homeScore, awayScore);
        if (status == null) {
            log.warn("API-Sports 경기 {}의 상태 {}를 알 수 없거나 결과가 없어 건너뜀", id, statusCode);
            return null;
        }

        String week = text(node.path("week"));
        SourceGame.Type type = SourceGame.Type.REGULAR;
        PostseasonRound round = null;
        if (week != null && !week.isBlank()) {
            type = SourceGame.Type.POSTSEASON;
            round = round(week);
            if (round == null) {
                log.warn("API-Sports 경기 {}의 week {}를 알 수 없어 라운드 없이 포스트시즌으로 넘김", id, week);
            }
        }
        SourceGame game = new SourceGame(String.valueOf(id), type, round, teamCode(homeId), teamCode(awayId), 0,
                startsAt, status, homeScore, awayScore);
        return new Mapped(id, game);
    }

    /**
     * status.short → 상태. 건너뛸 것이면 null.
     * NS 예정, IN1~IN9 등 IN 으로 시작하는 코드·INTR 진행, FT 종료(점수가 없어도), CANC·ABD 취소(노게임),
     * AWD 는 점수가 있으면 종료이고 없으면 건너뛴다.
     * POST(연기)는 점수가 하나라도 있으면 중단(SUSPENDED), 없으면 취소다. 출처에 서스펜디드 코드가 없어서, 시작한 뒤
     * 연기된 경기를 취소로 받으면 중단 시점 점수를 보고 거래할 수 있게 되기 때문이다. 노게임이 이렇게 오면 거래가
     * 막힌 채 남으므로 경기 미종료 알림을 받은 운영자가 수동으로 취소한다(2024 시즌 자료의 노게임은 ABD 였다).
     */
    static GameStatus status(String code, Integer homeScore, Integer awayScore) {
        if (code == null) {
            return null;
        }
        return switch (code) {
            case "NS" -> GameStatus.SCHEDULED;
            case "FT" -> GameStatus.FINAL;
            case "POST" -> homeScore != null || awayScore != null ? GameStatus.SUSPENDED : GameStatus.CANCELED;
            case "CANC", "ABD" -> GameStatus.CANCELED;
            case "AWD" -> homeScore != null && awayScore != null ? GameStatus.FINAL : null;
            case "INTR" -> GameStatus.IN_PROGRESS;
            default -> code.startsWith("IN") ? GameStatus.IN_PROGRESS : null;
        };
    }

    /** week → 포스트시즌 라운드. 모르는 값이면 null. */
    static PostseasonRound round(String week) {
        return switch (week.trim()) {
            case "Quarter-finals" -> PostseasonRound.SEMI_PLAYOFF;
            case "Semi-finals" -> PostseasonRound.PLAYOFF;
            case "Final" -> PostseasonRound.KOREAN_SERIES;
            default -> null;
        };
    }

    static String teamCode(long apiTeamId) {
        String code = TEAM_CODES.get(apiTeamId);
        return code != null ? code : UNMAPPED_TEAM_PREFIX + apiTeamId;
    }

    /** 받은 묶음에서 (KST 경기일, 두 구단)이 둘 이상이면 시작 시각(같으면 ID) 순으로 1, 2, … 아니면 0. 시작 시각 순으로 돌려준다. */
    static List<SourceGame> numberDoubleHeaders(List<Mapped> games) {
        Comparator<Mapped> byStart = Comparator.comparing((Mapped m) -> m.game().startsAt())
                .thenComparingLong(Mapped::id);
        Map<String, List<Mapped>> groups = new HashMap<>();
        for (Mapped m : games) {
            groups.computeIfAbsent(doubleHeaderKey(m.game()), k -> new ArrayList<>()).add(m);
        }
        Map<Long, Integer> numbers = new HashMap<>();
        for (List<Mapped> group : groups.values()) {
            if (group.size() < 2) {
                continue;
            }
            List<Mapped> sorted = group.stream().sorted(byStart).toList();
            for (int i = 0; i < sorted.size(); i++) {
                numbers.put(sorted.get(i).id(), i + 1);
            }
        }
        return games.stream()
                .sorted(byStart)
                .map(m -> withDoubleHeaderNo(m.game(), numbers.getOrDefault(m.id(), 0)))
                .toList();
    }

    private static String doubleHeaderKey(SourceGame game) {
        String home = game.homeTeamCode();
        String away = game.awayTeamCode();
        String pair = home.compareTo(away) <= 0 ? home + "|" + away : away + "|" + home;
        return KoreaTime.dateOf(game.startsAt()) + "|" + pair;
    }

    private static SourceGame withDoubleHeaderNo(SourceGame g, int no) {
        return new SourceGame(g.sourceGameId(), g.gameType(), g.postseasonRound(), g.homeTeamCode(), g.awayTeamCode(),
                no, g.startsAt(), g.status(), g.homeScore(), g.awayScore());
    }

    /** timestamp(epoch 초)를 쓰고, 없으면 date(ISO, 오프셋 포함)를 읽는다. */
    private static Instant startsAt(JsonNode node) {
        Long timestamp = integral(node.path("timestamp"));
        if (timestamp != null) {
            return Instant.ofEpochSecond(timestamp);
        }
        String date = text(node.path("date"));
        if (date == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(date).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Integer score(JsonNode node, String side) {
        Long total = integral(node.path("scores").path(side).path("total"));
        return total == null ? null : Math.toIntExact(total);
    }

    private static Long integral(JsonNode node) {
        if (node == null) {
            return null;
        }
        if (node.isIntegralNumber() && node.canConvertToLong()) {
            return node.longValue();
        }
        if (node.isString()) {
            try {
                return Long.parseLong(node.stringValue().trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static String text(JsonNode node) {
        return node != null && node.isString() ? node.stringValue() : null;
    }

    /** 바꾼 경기와 정렬용 숫자 ID. */
    record Mapped(long id, SourceGame game) {
    }
}
