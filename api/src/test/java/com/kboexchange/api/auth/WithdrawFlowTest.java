package com.kboexchange.api.auth;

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
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 탈퇴 API 계약(docs/api/home.md '탈퇴 처리 · 즉시')을 실제 세션 저장소와 테스트 DB 위에서 확인한다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class WithdrawFlowTest {

    private static final String SESSION_COOKIE = "SESSION";
    private static final String XSRF_COOKIE = "XSRF-TOKEN";
    private static final String XSRF_HEADER = "X-XSRF-TOKEN";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private FindByIndexNameSessionRepository<? extends Session> sessionRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private Clock clock;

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
        FindByIndexNameSessionRepository repo = sessionRepository;
        Session session = repo.createSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        repo.save(session);
        return new Cookie(SESSION_COOKIE, Base64.getEncoder().encodeToString(session.getId().getBytes(StandardCharsets.UTF_8)));
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder builder, Cookie sessionCookie) throws Exception {
        MvcResult result = mvc.perform(get("/api/auth/csrf")).andExpect(status().isNoContent()).andReturn();
        Cookie xsrf = result.getResponse().getCookie(XSRF_COOKIE);
        builder.cookie(xsrf).header(XSRF_HEADER, xsrf.getValue()).contentType(MediaType.APPLICATION_JSON);
        return sessionCookie == null ? builder : builder.cookie(sessionCookie);
    }

    @Test
    @DisplayName("세션 저장소는 로그인 사용자의 세션을 사용자 ID(PRINCIPAL_NAME)로 찾을 수 있다")
    void sessionsAreIndexedByUserId() {
        User user = newUser();
        loginAs(user);
        loginAs(user);

        assertThat(sessionRepository.findByPrincipalName(AuthenticatedUser.principalNameOf(user.getId()))).hasSize(2);
    }

    @Test
    @DisplayName("탈퇴하면 204, SESSION 쿠키가 지워지고, 이 사람의 다른 기기 세션도 끝나며 withdrawn_at 이 찍힌다. 다시 눌러도 204")
    void withdrawEndsAllSessions() throws Exception {
        User user = newUser();
        Cookie phone = loginAs(user);
        Cookie laptop = loginAs(user);
        mvc.perform(withCsrf(post("/api/leagues"), phone).content("{\"name\":\"탈퇴 리그\"}")).andExpect(status().isCreated());
        mvc.perform(get("/api/me").cookie(laptop)).andExpect(status().isOk());

        MvcResult result = mvc.perform(withCsrf(post("/api/me/withdraw"), phone))
                .andExpect(status().isNoContent())
                .andExpect(header().exists("Set-Cookie"))
                .andReturn();
        String setCookie = String.join(" ", result.getResponse().getHeaders("Set-Cookie"));
        assertThat(setCookie).contains(SESSION_COOKIE + "=").containsIgnoringCase("Max-Age=0");

        mvc.perform(get("/api/me").cookie(phone)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").cookie(laptop)).andExpect(status().isUnauthorized());
        assertThat(sessionRepository.findByPrincipalName(AuthenticatedUser.principalNameOf(user.getId()))).isEmpty();

        User reloaded = userRepository.findById(user.getId()).orElseThrow();
        assertThat(reloaded.isWithdrawn()).isTrue();
        // 혼자였던 리그는 즉시 지워진다.
        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_leagues WHERE owner_user_id = :id").param("id", user.getId())
                .query(Long.class).single()).isZero();

        // 이미 탈퇴한 사람(삭제 배치 전)이 어떤 경로로든 세션을 얻어 다시 눌러도 204.
        Cookie again = loginAs(user);
        mvc.perform(withCsrf(post("/api/me/withdraw"), again)).andExpect(status().isNoContent());
        assertThat(userRepository.findById(user.getId()).orElseThrow().getWithdrawnAt()).isEqualTo(reloaded.getWithdrawnAt());
    }

    @Test
    @DisplayName("로그인하지 않으면 401, CSRF 헤더가 없으면 403")
    void guards() throws Exception {
        User user = newUser();
        Cookie session = loginAs(user);

        mvc.perform(withCsrf(post("/api/me/withdraw"), null)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/me/withdraw").cookie(session))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertThat(userRepository.findById(user.getId()).orElseThrow().isWithdrawn()).isFalse();
    }
}
