package com.kboexchange.api.home;

import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.auth.security.SessionAuthenticator;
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
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 홈 API 계약(docs/api/home.md '홈 응답')을 실제 세션 저장소와 테스트 DB 위에서 확인한다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HomeFlowTest {

    private static final String SESSION_COOKIE = "SESSION";
    private static final String XSRF_COOKIE = "XSRF-TOKEN";
    private static final String XSRF_HEADER = "X-XSRF-TOKEN";
    private static final long LG = 1;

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

    @AfterEach
    void cleanUp() {
        for (Long userId : createdUserIds) {
            jdbc.sql("DELETE FROM tb_leagues WHERE owner_user_id = :id").param("id", userId).update();
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", userId).update();
        }
    }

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

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder builder, Cookie sessionCookie) throws Exception {
        MvcResult result = mvc.perform(get("/api/auth/csrf")).andExpect(status().isNoContent()).andReturn();
        Cookie xsrf = result.getResponse().getCookie(XSRF_COOKIE);
        return builder.cookie(xsrf, sessionCookie).header(XSRF_HEADER, xsrf.getValue()).contentType(MediaType.APPLICATION_JSON);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private long createLeague(Cookie session) throws Exception {
        MvcResult result = mvc.perform(withCsrf(post("/api/leagues"), session).content("{\"name\":\"홈 테스트\"}"))
                .andExpect(status().isCreated()).andReturn();
        return json(result).get("leagueId").asLong();
    }

    private void buy(Cookie session, long leagueId, long teamId, int qty) throws Exception {
        mvc.perform(withCsrf(post("/api/orders"), session).content("{\"leagueId\":" + leagueId + ",\"teamId\":" + teamId
                        + ",\"side\":\"BUY\",\"qty\":" + qty + ",\"clientOrderId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("로그인하지 않으면 401, leagueId 가 없으면 400, 멤버가 아니면 403 NOT_LEAGUE_MEMBER")
    void guards() throws Exception {
        Cookie me = loginAs(newUser());
        Cookie stranger = loginAs(newUser());
        long leagueId = createLeague(me);

        mvc.perform(get("/api/home").param("leagueId", String.valueOf(leagueId)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/api/home").cookie(me))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/home").param("leagueId", String.valueOf(leagueId)).cookie(stranger))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_LEAGUE_MEMBER"));
        mvc.perform(get("/api/home").param("leagueId", "999999").cookie(me))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LEAGUE_NOT_FOUND"));
    }

    @Test
    @DisplayName("홈 응답 모양: 총자산 카드(LIVE 순위), 오늘 경기, 보유(평가액 순), 어제 정산 null, 시즌 상태")
    void homeShape() throws Exception {
        Cookie me = loginAs(newUser());
        long leagueId = createLeague(me);
        buy(me, leagueId, LG, 10);

        MvcResult result = mvc.perform(get("/api/home").param("leagueId", String.valueOf(leagueId)).cookie(me))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serverTime").isString())
                .andExpect(jsonPath("$.league.leagueId").value(leagueId))
                .andExpect(jsonPath("$.league.name").value("홈 테스트"))
                .andExpect(jsonPath("$.league.memberCount").value(1))
                .andExpect(jsonPath("$.assets.cash").value(900000))
                .andExpect(jsonPath("$.assets.holdingsValue").value(100000))
                .andExpect(jsonPath("$.assets.totalAssets").value(1000000))
                .andExpect(jsonPath("$.assets.initialCash").value(1000000))
                .andExpect(jsonPath("$.assets.returnPct").value(0.0))
                .andExpect(jsonPath("$.assets.rank").value(1))
                .andExpect(jsonPath("$.assets.rankBasis").value("LIVE"))
                .andExpect(jsonPath("$.assets.rankAsOf").isEmpty())
                .andExpect(jsonPath("$.todayGames.kstDate").isString())
                .andExpect(jsonPath("$.todayGames.state").value("NO_GAME"))
                .andExpect(jsonPath("$.todayGames.firstStartsAt").isEmpty())
                .andExpect(jsonPath("$.todayGames.games").isArray())
                .andExpect(jsonPath("$.holdings.length()").value(1))
                .andExpect(jsonPath("$.holdings[0].teamId").value(LG))
                .andExpect(jsonPath("$.holdings[0].shortName").value("LG"))
                .andExpect(jsonPath("$.holdings[0].qty").value(10))
                .andExpect(jsonPath("$.holdings[0].price").value(10000))
                .andExpect(jsonPath("$.holdings[0].valuation").value(100000))
                .andExpect(jsonPath("$.holdings[0].changePct").isNumber())
                .andExpect(jsonPath("$.holdings[0].changeAmount").value(0))
                .andExpect(jsonPath("$.lastSettlement").isEmpty())
                .andExpect(jsonPath("$.daysToOpening").isEmpty())
                .andReturn();
        String seasonState = json(result).get("seasonState").asString();
        assertThat(seasonState).isIn("PRE_SEASON", "IN_SEASON");
        assertThat(json(result).get("todayGames").get("kstDate").asString()).matches("\\d{4}-\\d{2}-\\d{2}");
    }
}
