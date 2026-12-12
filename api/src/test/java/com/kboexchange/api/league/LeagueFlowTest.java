package com.kboexchange.api.league;

import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.auth.security.SessionAuthenticator;
import com.kboexchange.api.auth.security.SessionKeys;
import com.kboexchange.domain.league.domain.League;
import com.kboexchange.domain.league.domain.LeagueMember;
import com.kboexchange.domain.league.repository.LeagueMemberRepository;
import com.kboexchange.domain.league.repository.LeagueRepository;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.repository.LoginLogRepository;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 리그 API 계약(docs/api/league.md)을 실제 세션 저장소와 테스트 DB 위에서 확인한다.
 * 로그인은 카카오 콜백이 남기는 것과 같은 세션(Spring Security 컨텍스트 + AuthenticatedUser)을 세션 저장소에 직접 만든다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LeagueFlowTest {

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
    private LeagueRepository leagueRepository;
    @Autowired
    private LeagueMemberRepository memberRepository;
    @Autowired
    private LoginLogRepository loginLogRepository;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;
    @Autowired
    private ObjectMapper objectMapper;

    private final List<Long> createdUserIds = new ArrayList<>();
    private final List<String> createdKakaoIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        // 가입 테스트가 만든 사용자도 거둔다.
        for (String kakaoId : createdKakaoIds) {
            userRepository.findByKakaoId(kakaoId).ifPresent(u -> createdUserIds.add(u.getId()));
        }
        for (Long userId : createdUserIds) {
            // 리그를 지우면 멤버·초대는 FK CASCADE 로, 다른 사용자의 last_league_id 는 SET NULL 로 정리된다.
            jdbc.sql("DELETE FROM tb_leagues WHERE owner_user_id = :id").param("id", userId).update();
            loginLogRepository.deleteAll(loginLogRepository.findByUserIdOrderByLoggedInAtDesc(userId));
        }
        for (Long userId : createdUserIds) {
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", userId).update();
        }
    }

    // ---- 도우미 ----

    private User newUser() {
        User user = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        createdUserIds.add(user.getId());
        return user;
    }

    /** 로그인한 세션을 만든다. SessionAuthenticator.login 이 남기는 것과 같은 모양. */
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

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Cookie pendingSignupSession(String kakaoId, String next) {
        SessionRepository repo = sessionRepository;
        Session session = repo.createSession();
        session.setAttribute(SessionKeys.PENDING_KAKAO_ID, kakaoId);
        session.setAttribute(SessionKeys.AUTH_NEXT, next);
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

    private JsonNode createLeague(Cookie session, String name) throws Exception {
        MvcResult result = mvc.perform(withCsrf(post("/api/leagues"), session)
                        .content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.leagueId").isNumber())
                .andExpect(jsonPath("$.inviteCode").isString())
                .andReturn();
        return json(result);
    }

    // ---- 인증 ----

    @Test
    @DisplayName("로그인하지 않은 리그 요청은 401 JSON, 초대 미리보기만 로그인 없이 된다")
    void leagueEndpointsRequireLogin() throws Exception {
        mvc.perform(get("/api/leagues")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(withCsrf(post("/api/leagues"), null).content("{\"name\":\"리그\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(withCsrf(post("/api/invites/ABCDEFGH/join"), null))
                .andExpect(status().isUnauthorized());
        mvc.perform(withCsrf(put("/api/me/last-league"), null).content("{\"leagueId\":1}"))
                .andExpect(status().isUnauthorized());

        // 미리보기는 열려 있다. 없는 코드라 404 지만 401 은 아니다.
        mvc.perform(get("/api/invites/ABCDEFGH"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INVITE_NOT_FOUND"));
    }

    // ---- 만들기와 목록 ----

    @Test
    @DisplayName("리그를 만들면 201 과 초대 코드, 목록에 OWNER 로 보이고 마지막 본 리그가 된다")
    void createAndList() throws Exception {
        Cookie owner = loginAs(newUser());

        JsonNode created = createLeague(owner, "우리 동네 야구단");
        long leagueId = created.get("leagueId").asLong();
        assertThat(created.get("inviteCode").asString()).matches("[A-HJ-NP-Z2-9]{8}");

        mvc.perform(get("/api/leagues").cookie(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leagues.length()").value(1))
                .andExpect(jsonPath("$.leagues[0].leagueId").value(leagueId))
                .andExpect(jsonPath("$.leagues[0].name").value("우리 동네 야구단"))
                .andExpect(jsonPath("$.leagues[0].memberCount").value(1))
                .andExpect(jsonPath("$.leagues[0].myRole").value("OWNER"))
                .andExpect(jsonPath("$.leagues[0].joinedAt").isString())
                .andExpect(jsonPath("$.lastLeagueId").value(leagueId));
    }

    @Test
    @DisplayName("이름이 2~20자가 아니면 400 INVALID_LEAGUE_NAME, 본문이 비면 400 INVALID_REQUEST")
    void createRejectsBadName() throws Exception {
        Cookie owner = loginAs(newUser());

        mvc.perform(withCsrf(post("/api/leagues"), owner).content("{\"name\":\"가\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_LEAGUE_NAME"));
        mvc.perform(withCsrf(post("/api/leagues"), owner).content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(withCsrf(post("/api/leagues"), owner).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    // ---- 상세 ----

    @Test
    @DisplayName("리그 상세는 멤버에게 200, 멤버가 아니면 403 NOT_LEAGUE_MEMBER, 없는 리그는 404")
    void detailVisibleOnlyToMembers() throws Exception {
        User ownerUser = newUser();
        Cookie owner = loginAs(ownerUser);
        Cookie stranger = loginAs(newUser());
        long leagueId = createLeague(owner, "친구 리그").get("leagueId").asLong();

        mvc.perform(get("/api/leagues/" + leagueId).cookie(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leagueId").value(leagueId))
                .andExpect(jsonPath("$.name").value("친구 리그"))
                .andExpect(jsonPath("$.memberCount").value(1))
                .andExpect(jsonPath("$.maxMembers").value(20))
                .andExpect(jsonPath("$.myRole").value("OWNER"))
                .andExpect(jsonPath("$.members.length()").value(1))
                .andExpect(jsonPath("$.members[0].userId").value(ownerUser.getId()))
                .andExpect(jsonPath("$.members[0].nickname").isEmpty())
                .andExpect(jsonPath("$.members[0].role").value("OWNER"))
                .andExpect(jsonPath("$.members[0].cash").doesNotExist());

        mvc.perform(get("/api/leagues/" + leagueId).cookie(stranger))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_LEAGUE_MEMBER"));
        mvc.perform(get("/api/leagues/999999999").cookie(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("LEAGUE_NOT_FOUND"));
    }

    // ---- 초대와 참여 ----

    @Test
    @DisplayName("초대 만들기 201(url 은 /invite/{code}), 미리보기, 참여 201, 다시 참여하면 409 ALREADY_MEMBER(leagueId 포함)")
    void inviteAndJoin() throws Exception {
        Cookie owner = loginAs(newUser());
        Cookie friend = loginAs(newUser());
        long leagueId = createLeague(owner, "친구 리그").get("leagueId").asLong();

        MvcResult inviteResult = mvc.perform(withCsrf(post("/api/leagues/" + leagueId + "/invites"), owner))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.inviteId").isNumber())
                .andReturn();
        JsonNode invite = json(inviteResult);
        String code = invite.get("inviteCode").asString();
        assertThat(invite.get("url").asString()).endsWith("/invite/" + code);
        assertThat(invite.get("url").asString()).startsWith("http");

        // 멤버가 아니면 초대를 만들 수 없다.
        mvc.perform(withCsrf(post("/api/leagues/" + leagueId + "/invites"), friend))
                .andExpect(status().isForbidden());

        // 미리보기: 로그인 없이, 로그인한 친구, 멤버인 리그장.
        mvc.perform(get("/api/invites/" + code))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.leagueName").value("친구 리그"))
                .andExpect(jsonPath("$.memberCount").value(1))
                .andExpect(jsonPath("$.maxMembers").value(20))
                .andExpect(jsonPath("$.full").value(false))
                .andExpect(jsonPath("$.inviterNickname").isEmpty())
                .andExpect(jsonPath("$.alreadyMember").value(false));
        mvc.perform(get("/api/invites/" + code).cookie(friend))
                .andExpect(jsonPath("$.alreadyMember").value(false));
        mvc.perform(get("/api/invites/" + code).cookie(owner))
                .andExpect(jsonPath("$.alreadyMember").value(true));

        // 참여.
        mvc.perform(withCsrf(post("/api/invites/" + code.toLowerCase() + "/join"), friend))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.leagueId").value(leagueId));

        mvc.perform(get("/api/leagues").cookie(friend))
                .andExpect(jsonPath("$.leagues[0].leagueId").value(leagueId))
                .andExpect(jsonPath("$.leagues[0].myRole").value("MEMBER"))
                .andExpect(jsonPath("$.leagues[0].memberCount").value(2))
                .andExpect(jsonPath("$.lastLeagueId").value(leagueId));

        // 다시 참여.
        mvc.perform(withCsrf(post("/api/invites/" + code + "/join"), friend))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_MEMBER"))
                .andExpect(jsonPath("$.leagueId").value(leagueId));

        // 없는 코드.
        mvc.perform(withCsrf(post("/api/invites/ZZZZZZZZ/join"), friend))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INVITE_NOT_FOUND"));
    }

    @Test
    @DisplayName("정원이 찬 리그에 참여하면 409 LEAGUE_FULL")
    void joinFullLeagueIs409() throws Exception {
        User ownerUser = newUser();
        Cookie owner = loginAs(ownerUser);
        Cookie second = loginAs(newUser());
        Cookie third = loginAs(newUser());
        League small = leagueRepository.save(League.create("둘만 리그", ownerUser.getId(), 2, clock.instant()));
        memberRepository.save(LeagueMember.owner(small.getId(), ownerUser.getId(), 1_000_000L, clock.instant()));

        String code = json(mvc.perform(withCsrf(post("/api/leagues/" + small.getId() + "/invites"), owner))
                .andExpect(status().isCreated()).andReturn()).get("inviteCode").asString();

        mvc.perform(withCsrf(post("/api/invites/" + code + "/join"), second)).andExpect(status().isCreated());
        mvc.perform(withCsrf(post("/api/invites/" + code + "/join"), third))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LEAGUE_FULL"));
        mvc.perform(get("/api/invites/" + code))
                .andExpect(jsonPath("$.full").value(true));
    }

    // ---- 마지막 본 리그 ----

    @Test
    @DisplayName("PUT /api/me/last-league 는 멤버인 리그면 204, 아니면 403")
    void lastLeague() throws Exception {
        Cookie owner = loginAs(newUser());
        Cookie stranger = loginAs(newUser());
        long first = createLeague(owner, "첫 리그").get("leagueId").asLong();
        long second = createLeague(owner, "둘째 리그").get("leagueId").asLong();

        mvc.perform(get("/api/leagues").cookie(owner)).andExpect(jsonPath("$.lastLeagueId").value(second));

        MvcResult result = mvc.perform(withCsrf(put("/api/me/last-league"), owner)
                        .content("{\"leagueId\":" + first + "}"))
                .andExpect(status().isNoContent())
                .andReturn();
        assertThat(result.getResponse().getContentAsString()).isEmpty();
        mvc.perform(get("/api/leagues").cookie(owner)).andExpect(jsonPath("$.lastLeagueId").value(first));

        mvc.perform(withCsrf(put("/api/me/last-league"), stranger).content("{\"leagueId\":" + first + "}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_LEAGUE_MEMBER"));
        mvc.perform(withCsrf(put("/api/me/last-league"), owner).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    // ---- 가입 흐름 연결 ----

    @Test
    @DisplayName("초대 링크로 들어와 가입하면 next 가 /invite/{code} 다")
    void signupFromInviteLinkReturnsInvitePath() throws Exception {
        String kakaoId = "test-" + UUID.randomUUID();
        createdKakaoIds.add(kakaoId);
        Cookie pending = pendingSignupSession(kakaoId, "/invite/A7K3PQ9D");

        mvc.perform(withCsrf(post("/api/signup"), pending)
                        .content("{\"nickname\":\"초대손님\","
                                + "\"agreements\":{\"age\":true,\"terms\":true,\"privacy\":true,\"analytics\":false},"
                                + "\"termsVersion\":\"2026-12-01\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.next").value("/invite/A7K3PQ9D"));
    }
}
