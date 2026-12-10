package com.kboexchange.api.market;

import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.auth.security.SessionAuthenticator;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 시세·주문 API 계약(docs/api/market.md)을 실제 세션 저장소와 테스트 DB 위에서 확인한다.
 * 기준가는 V4 seed 개막가 10,000P. 경기는 tb_games 에 직접 넣는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MarketFlowTest {

    private static final String SESSION_COOKIE = "SESSION";
    private static final String XSRF_COOKIE = "XSRF-TOKEN";
    private static final String XSRF_HEADER = "X-XSRF-TOKEN";
    private static final long LG = 1;
    private static final long SS = 5;
    private static final long NC = 6;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private SessionRepository<? extends Session> sessionRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;
    @Autowired
    private ObjectMapper objectMapper;

    private final List<Long> createdUserIds = new ArrayList<>();
    private final List<Long> createdGameIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Long gameId : createdGameIds) {
            jdbc.sql("DELETE FROM tb_games WHERE id = :id").param("id", gameId).update();
        }
        for (Long userId : createdUserIds) {
            // 리그를 지우면 멤버·보유·주문은 FK CASCADE 로 정리된다.
            jdbc.sql("DELETE FROM tb_leagues WHERE owner_user_id = :id").param("id", userId).update();
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", userId).update();
        }
    }

    // ---- 도우미 ----

    private User newUser() {
        User user = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        createdUserIds.add(user.getId());
        return user;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Cookie loginAs(User user) {
        SecurityContextImpl context = new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(
                new AuthenticatedUser(user.getId()), null,
                List.of(new SimpleGrantedAuthority(SessionAuthenticator.ROLE_USER))));
        SessionRepository repo = sessionRepository;
        Session session = repo.createSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        repo.save(session);
        return new Cookie(SESSION_COOKIE, Base64.getEncoder().encodeToString(session.getId().getBytes(StandardCharsets.UTF_8)));
    }

    private Cookie xsrfCookie() throws Exception {
        MvcResult result = mvc.perform(get("/api/auth/csrf")).andExpect(status().isNoContent()).andReturn();
        return result.getResponse().getCookie(XSRF_COOKIE);
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder builder, Cookie sessionCookie) throws Exception {
        Cookie xsrf = xsrfCookie();
        builder.cookie(xsrf).header(XSRF_HEADER, xsrf.getValue()).contentType(MediaType.APPLICATION_JSON);
        return sessionCookie == null ? builder : builder.cookie(sessionCookie);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private long createLeague(Cookie session) throws Exception {
        MvcResult result = mvc.perform(withCsrf(post("/api/leagues"), session).content("{\"name\":\"시세 테스트\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return json(result).get("leagueId").asLong();
    }

    private String orderBody(long leagueId, long teamId, String side, int qty, String clientOrderId, Long expectedPrice) {
        return "{\"leagueId\":" + leagueId + ",\"teamId\":" + teamId + ",\"side\":\"" + side + "\",\"qty\":" + qty
                + ",\"clientOrderId\":\"" + clientOrderId + "\""
                + (expectedPrice == null ? "" : ",\"expectedPrice\":" + expectedPrice) + "}";
    }

    /** 오늘(한국 날짜) 경기 한 행을 직접 넣는다. */
    private void todayGame(long homeTeamId, long awayTeamId, Instant startsAt, String status) {
        Instant now = clock.instant();
        jdbc.sql("""
                        INSERT INTO tb_games (season_year, game_date, starts_at, home_team_id, away_team_id, double_header_no,
                                              status, created_at, updated_at)
                        VALUES (:season, :date, :startsAt, :home, :away, 0, :status, :now, :now)
                        """)
                .param("season", KoreaTime.dateOf(now).getYear())
                .param("date", KoreaTime.dateOf(now))
                .param("startsAt", LocalDateTime.ofInstant(startsAt, ZoneOffset.UTC))
                .param("home", homeTeamId)
                .param("away", awayTeamId)
                .param("status", status)
                .param("now", LocalDateTime.ofInstant(now, ZoneOffset.UTC))
                .update();
        Long id = jdbc.sql("SELECT MAX(id) FROM tb_games WHERE home_team_id = :home AND away_team_id = :away")
                .param("home", homeTeamId).param("away", awayTeamId).query(Long.class).single();
        createdGameIds.add(id);
    }

    // ---- 인증 ----

    @Test
    @DisplayName("로그인하지 않으면 시세·주문 모두 401 JSON")
    void requiresLogin() throws Exception {
        mvc.perform(get("/api/teams")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/teams/1?leagueId=1")).andExpect(status().isUnauthorized());
        mvc.perform(withCsrf(post("/api/orders"), null)
                        .content(orderBody(1, 1, "BUY", 1, UUID.randomUUID().toString(), null)))
                .andExpect(status().isUnauthorized());
    }

    // ---- 시세 ----

    @Test
    @DisplayName("GET /api/teams 는 leagueId 없이도 200(myQty null), 주면 보유 수량, 멤버 아니면 403")
    void teamsList() throws Exception {
        Cookie me = loginAs(newUser());
        Cookie stranger = loginAs(newUser());
        long leagueId = createLeague(me);

        mvc.perform(get("/api/teams").cookie(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serverTime").isString())
                .andExpect(jsonPath("$.teams.length()").value(10))
                .andExpect(jsonPath("$.teams[0].teamId").value(1))
                .andExpect(jsonPath("$.teams[0].code").value("LG"))
                .andExpect(jsonPath("$.teams[0].name").value("LG 트윈스"))
                .andExpect(jsonPath("$.teams[0].shortName").value("LG"))
                .andExpect(jsonPath("$.teams[0].price").value(10000))
                .andExpect(jsonPath("$.teams[0].changePct").isNumber())
                .andExpect(jsonPath("$.teams[0].changeAmount").value(0))
                .andExpect(jsonPath("$.teams[0].tradingHalted").value(false))
                .andExpect(jsonPath("$.teams[0].haltReason").isEmpty())
                .andExpect(jsonPath("$.teams[0].myQty").isEmpty());

        mvc.perform(get("/api/teams").param("leagueId", String.valueOf(leagueId)).cookie(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.teams[0].myQty").value(0));

        mvc.perform(get("/api/teams").param("leagueId", String.valueOf(leagueId)).cookie(stranger))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_LEAGUE_MEMBER"));
    }

    @Test
    @DisplayName("오늘 경기가 시작된 구단은 todayGame 과 tradingHalted 가 채워지고 startsAt 은 UTC ISO 다")
    void teamsListShowsTodayGame() throws Exception {
        Cookie me = loginAs(newUser());
        Instant startsAt = clock.instant().minus(Duration.ofMinutes(10));
        todayGame(SS, NC, startsAt, "IN_PROGRESS");

        MvcResult result = mvc.perform(get("/api/teams").cookie(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.teams[4].teamId").value(SS))
                .andExpect(jsonPath("$.teams[4].todayGame.opponentShortName").value("NC"))
                .andExpect(jsonPath("$.teams[4].todayGame.isHome").value(true))
                .andExpect(jsonPath("$.teams[4].todayGame.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.teams[4].tradingHalted").value(true))
                .andExpect(jsonPath("$.teams[4].haltReason").value("IN_GAME"))
                .andExpect(jsonPath("$.teams[5].todayGame.isHome").value(false))
                .andExpect(jsonPath("$.teams[0].todayGame").isEmpty())
                .andReturn();
        String startsAtText = json(result).get("teams").get(4).get("todayGame").get("startsAt").asString();
        assertThat(Instant.parse(startsAtText)).isEqualTo(startsAt.truncatedTo(java.time.temporal.ChronoUnit.MICROS));
    }

    @Test
    @DisplayName("GET /api/teams/{id} 는 leagueId 가 없으면 400, 멤버 아니면 403, 없는 구단 404, 멤버면 상세 200")
    void teamDetail() throws Exception {
        Cookie me = loginAs(newUser());
        Cookie stranger = loginAs(newUser());
        long leagueId = createLeague(me);

        mvc.perform(get("/api/teams/" + LG).cookie(me))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/teams/" + LG).param("leagueId", String.valueOf(leagueId)).cookie(stranger))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_LEAGUE_MEMBER"));
        mvc.perform(get("/api/teams/999").param("leagueId", String.valueOf(leagueId)).cookie(me))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TEAM_NOT_FOUND"));

        mvc.perform(get("/api/teams/" + LG).param("leagueId", String.valueOf(leagueId)).cookie(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serverTime").isString())
                .andExpect(jsonPath("$.team.teamId").value(LG))
                .andExpect(jsonPath("$.team.price").value(10000))
                .andExpect(jsonPath("$.team.myQty").value(0))
                .andExpect(jsonPath("$.series[0].price").value(10000))
                .andExpect(jsonPath("$.series[0].gameDate").isString())
                .andExpect(jsonPath("$.recentGames.length()").value(10))
                .andExpect(jsonPath("$.recentGames[0].gameDate").isString())
                .andExpect(jsonPath("$.recentGames[0].dividendPerShare").isEmpty())
                .andExpect(jsonPath("$.holding").isEmpty())
                .andExpect(jsonPath("$.cash").value(1000000));
    }

    // ---- 주문 ----

    @Test
    @DisplayName("매수 201 → 상세에 보유 반영 → 같은 clientOrderId 재요청은 같은 201과 orderId → 매도 201")
    void placeOrdersAndIdempotency() throws Exception {
        Cookie me = loginAs(newUser());
        long leagueId = createLeague(me);
        String clientOrderId = UUID.randomUUID().toString();

        MvcResult first = mvc.perform(withCsrf(post("/api/orders"), me)
                        .content(orderBody(leagueId, LG, "BUY", 10, clientOrderId, 10_000L)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FILLED"))
                .andExpect(jsonPath("$.clientOrderId").value(clientOrderId))
                .andExpect(jsonPath("$.side").value("BUY"))
                .andExpect(jsonPath("$.qty").value(10))
                .andExpect(jsonPath("$.price").value(10000))
                .andExpect(jsonPath("$.amount").value(100000))
                .andExpect(jsonPath("$.cashAfter").value(900000))
                .andExpect(jsonPath("$.qtyAfter").value(10))
                .andReturn();
        long orderId = json(first).get("orderId").asLong();

        mvc.perform(get("/api/teams/" + LG).param("leagueId", String.valueOf(leagueId)).cookie(me))
                .andExpect(jsonPath("$.team.myQty").value(10))
                .andExpect(jsonPath("$.holding.qty").value(10))
                .andExpect(jsonPath("$.holding.avgBuyPrice").value(10000))
                .andExpect(jsonPath("$.holding.valuation").value(100000))
                .andExpect(jsonPath("$.holding.returnPct").value(0.0))
                .andExpect(jsonPath("$.cash").value(900000));

        // 두 번 눌러도 체결은 1건(ORD-01 완료 기준).
        mvc.perform(withCsrf(post("/api/orders"), me)
                        .content(orderBody(leagueId, LG, "BUY", 10, clientOrderId, 10_000L)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.orderId").value(orderId))
                .andExpect(jsonPath("$.cashAfter").value(900000));
        mvc.perform(get("/api/teams/" + LG).param("leagueId", String.valueOf(leagueId)).cookie(me))
                .andExpect(jsonPath("$.cash").value(900000));

        mvc.perform(withCsrf(post("/api/orders"), me)
                        .content(orderBody(leagueId, LG, "SELL", 10, UUID.randomUUID().toString(), null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.side").value("SELL"))
                .andExpect(jsonPath("$.cashAfter").value(1000000))
                .andExpect(jsonPath("$.qtyAfter").value(0));
    }

    @Test
    @DisplayName("거절은 200 REJECTED 와 이유·문구·지금 기준가, 재요청도 같은 200")
    void rejectedOrders() throws Exception {
        Cookie me = loginAs(newUser());
        long leagueId = createLeague(me);
        String clientOrderId = UUID.randomUUID().toString();

        MvcResult rejected = mvc.perform(withCsrf(post("/api/orders"), me)
                        .content(orderBody(leagueId, LG, "BUY", 101, clientOrderId, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.reason").value("INSUFFICIENT_CASH"))
                .andExpect(jsonPath("$.message").isString())
                .andExpect(jsonPath("$.price").value(10000))
                .andReturn();
        long orderId = json(rejected).get("orderId").asLong();
        mvc.perform(withCsrf(post("/api/orders"), me)
                        .content(orderBody(leagueId, LG, "BUY", 101, clientOrderId, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(orderId));

        mvc.perform(withCsrf(post("/api/orders"), me)
                        .content(orderBody(leagueId, LG, "BUY", 1, UUID.randomUUID().toString(), 9_900L)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("PRICE_CHANGED"));
        mvc.perform(withCsrf(post("/api/orders"), me)
                        .content(orderBody(leagueId, LG, "SELL", 1, UUID.randomUUID().toString(), null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("INSUFFICIENT_QTY"));
        mvc.perform(withCsrf(post("/api/orders"), me)
                        .content(orderBody(leagueId, LG, "BUY", 0, UUID.randomUUID().toString(), null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("INVALID_QTY"));

        // 경기 시작 1초 뒤 도착한 주문은 거절(ORD-01 완료 기준).
        todayGame(LG, NC, clock.instant().minus(Duration.ofSeconds(1)), "SCHEDULED");
        mvc.perform(withCsrf(post("/api/orders"), me)
                        .content(orderBody(leagueId, LG, "BUY", 1, UUID.randomUUID().toString(), null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("TRADING_CLOSED"));

        mvc.perform(get("/api/teams/" + LG).param("leagueId", String.valueOf(leagueId)).cookie(me))
                .andExpect(jsonPath("$.cash").value(1000000))
                .andExpect(jsonPath("$.team.tradingHalted").value(true));
    }

    @Test
    @DisplayName("멤버 아닌 리그 주문은 403, 본문이 틀리면 400 INVALID_REQUEST")
    void orderErrors() throws Exception {
        Cookie me = loginAs(newUser());
        Cookie stranger = loginAs(newUser());
        long leagueId = createLeague(me);

        mvc.perform(withCsrf(post("/api/orders"), stranger)
                        .content(orderBody(leagueId, LG, "BUY", 1, UUID.randomUUID().toString(), null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_LEAGUE_MEMBER"));

        mvc.perform(withCsrf(post("/api/orders"), me).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(withCsrf(post("/api/orders"), me)
                        .content(orderBody(leagueId, LG, "BUY", 1, "not-a-uuid", null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(withCsrf(post("/api/orders"), me)
                        .content("{\"leagueId\":" + leagueId + ",\"teamId\":1,\"side\":\"HOLD\",\"qty\":1,"
                                + "\"clientOrderId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(withCsrf(post("/api/orders"), me)
                        .content(orderBody(leagueId, 999, "BUY", 1, UUID.randomUUID().toString(), null)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TEAM_NOT_FOUND"));
    }
}
