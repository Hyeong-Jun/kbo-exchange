package com.kboexchange.api.league;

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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 리그 순위 API 계약(docs/api/home.md '순위 응답')을 실제 세션 저장소와 테스트 DB 위에서 확인한다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RankingFlowTest {

    private static final String SESSION_COOKIE = "SESSION";
    private static final String XSRF_COOKIE = "XSRF-TOKEN";
    private static final String XSRF_HEADER = "X-XSRF-TOKEN";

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

    @Test
    @DisplayName("순위는 로그인한 멤버만 볼 수 있고(401/403), 두 멤버가 0% 동률이면 먼저 들어온 사람이 1위다")
    void rankingShape() throws Exception {
        User owner = newUser();
        User friend = newUser();
        Cookie ownerSession = loginAs(owner);
        Cookie friendSession = loginAs(friend);
        Cookie stranger = loginAs(newUser());

        MvcResult created = mvc.perform(withCsrf(post("/api/leagues"), ownerSession).content("{\"name\":\"순위 리그\"}"))
                .andExpect(status().isCreated()).andReturn();
        long leagueId = json(created).get("leagueId").asLong();
        String code = json(created).get("inviteCode").asString();
        mvc.perform(withCsrf(post("/api/invites/" + code + "/join"), friendSession)).andExpect(status().isCreated());

        mvc.perform(get("/api/leagues/" + leagueId + "/ranking"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/leagues/" + leagueId + "/ranking").cookie(stranger))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_LEAGUE_MEMBER"));
        mvc.perform(get("/api/leagues/999999/ranking").cookie(ownerSession))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LEAGUE_NOT_FOUND"));

        mvc.perform(get("/api/leagues/" + leagueId + "/ranking").cookie(friendSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serverTime").isString())
                .andExpect(jsonPath("$.league.leagueId").value(leagueId))
                .andExpect(jsonPath("$.league.name").value("순위 리그"))
                .andExpect(jsonPath("$.league.memberCount").value(2))
                .andExpect(jsonPath("$.league.maxMembers").value(20))
                .andExpect(jsonPath("$.basis").value("LIVE"))
                .andExpect(jsonPath("$.asOf").isEmpty())
                .andExpect(jsonPath("$.myUserId").value(friend.getId()))
                .andExpect(jsonPath("$.rows.length()").value(2))
                .andExpect(jsonPath("$.rows[0].rank").value(1))
                .andExpect(jsonPath("$.rows[0].userId").value(owner.getId()))
                .andExpect(jsonPath("$.rows[0].nickname").isEmpty())
                .andExpect(jsonPath("$.rows[0].returnPct").value(0.0))
                .andExpect(jsonPath("$.rows[0].rankChange").isEmpty())
                .andExpect(jsonPath("$.rows[0].joinedAt").isString())
                .andExpect(jsonPath("$.rows[1].rank").value(2))
                .andExpect(jsonPath("$.rows[1].userId").value(friend.getId()))
                // 다른 사람의 현금·보유·총자산은 없다(LEG-01 ③).
                .andExpect(jsonPath("$.rows[0].cash").doesNotExist())
                .andExpect(jsonPath("$.rows[0].totalAssets").doesNotExist());
    }

    @Test
    @DisplayName("혼자인 리그도 내 행 하나를 준다")
    void aloneLeague() throws Exception {
        User owner = newUser();
        Cookie session = loginAs(owner);
        MvcResult created = mvc.perform(withCsrf(post("/api/leagues"), session).content("{\"name\":\"혼자 리그\"}"))
                .andExpect(status().isCreated()).andReturn();
        long leagueId = json(created).get("leagueId").asLong();

        mvc.perform(get("/api/leagues/" + leagueId + "/ranking").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.league.memberCount").value(1))
                .andExpect(jsonPath("$.rows.length()").value(1))
                .andExpect(jsonPath("$.rows[0].userId").value(owner.getId()))
                .andExpect(jsonPath("$.rows[0].rank").value(1));
    }

    @Test
    @DisplayName("닉네임을 바꾸면 다른 멤버가 보는 리그 순위와 리그 상세 멤버 목록에 바로 나온다(MY-01 ⑤)")
    void changedNicknameShowsInRankingAndMembers() throws Exception {
        User owner = newUser();
        User friend = newUser();
        Cookie ownerSession = loginAs(owner);
        Cookie friendSession = loginAs(friend);
        MvcResult created = mvc.perform(withCsrf(post("/api/leagues"), ownerSession).content("{\"name\":\"닉네임 리그\"}"))
                .andExpect(status().isCreated()).andReturn();
        long leagueId = json(created).get("leagueId").asLong();
        String code = json(created).get("inviteCode").asString();
        mvc.perform(withCsrf(post("/api/invites/" + code + "/join"), friendSession)).andExpect(status().isCreated());

        // 규칙 전 계정이라 처음에는 닉네임이 없다.
        mvc.perform(get("/api/leagues/" + leagueId + "/ranking").cookie(friendSession))
                .andExpect(jsonPath("$.rows[0].userId").value(owner.getId()))
                .andExpect(jsonPath("$.rows[0].nickname").isEmpty());

        mvc.perform(withCsrf(put("/api/me/nickname"), ownerSession).content("{\"nickname\":\"리그장\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("리그장"));

        mvc.perform(get("/api/leagues/" + leagueId + "/ranking").cookie(friendSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].userId").value(owner.getId()))
                .andExpect(jsonPath("$.rows[0].nickname").value("리그장"))
                .andExpect(jsonPath("$.rows[1].userId").value(friend.getId()))
                .andExpect(jsonPath("$.rows[1].nickname").isEmpty());
        mvc.perform(get("/api/leagues/" + leagueId).cookie(friendSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.members.length()").value(2))
                .andExpect(jsonPath("$.members[?(@.userId == " + owner.getId() + ")].nickname").value("리그장"));
    }
}
