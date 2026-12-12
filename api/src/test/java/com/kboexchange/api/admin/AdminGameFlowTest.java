package com.kboexchange.api.admin;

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
import org.springframework.jdbc.support.GeneratedKeyHolder;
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

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 운영자 수동 정산 API(docs/api/settlement.md '수동 정산 API')를 실제 세션 저장소와 테스트 DB 위에서 확인한다.
 * 401(미로그인), 403(일반 사용자, 권한을 뺀 운영자), 200(운영자)과 감사 기록, 409, 400, 404.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminGameFlowTest {

    private static final String XSRF_COOKIE = "XSRF-TOKEN";
    private static final String XSRF_HEADER = "X-XSRF-TOKEN";
    private static final long LG = 1;
    private static final long OB = 2;
    private static final long SSG = 3;
    private static final long KT = 4;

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

    private final List<Long> userIds = new ArrayList<>();
    private final List<Long> gameIds = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Long id : gameIds) {
            jdbc.sql("DELETE FROM tb_admin_audit_logs WHERE target_type = 'GAME' AND target_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_settlements WHERE game_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_team_prices WHERE game_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_games WHERE id = :id").param("id", id).update();
        }
        for (Long id : userIds) {
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", id).update();
        }
    }

    // ---- 도우미 ----

    private User newUser(boolean admin) {
        User user = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        userIds.add(user.getId());
        if (admin) {
            setRole(user, "ADMIN");
        }
        return user;
    }

    private void setRole(User user, String role) {
        jdbc.sql("UPDATE tb_users SET role = :r WHERE id = :id").param("r", role).param("id", user.getId()).update();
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
        return new Cookie("SESSION", Base64.getEncoder().encodeToString(session.getId().getBytes(StandardCharsets.UTF_8)));
    }

    private MockHttpServletRequestBuilder resultRequest(long gameId, Cookie session, String body) throws Exception {
        MvcResult csrf = mvc.perform(get("/api/auth/csrf")).andExpect(status().isNoContent()).andReturn();
        Cookie xsrf = csrf.getResponse().getCookie(XSRF_COOKIE);
        MockHttpServletRequestBuilder builder = post("/api/admin/games/" + gameId + "/result")
                .cookie(xsrf).header(XSRF_HEADER, xsrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
        return session == null ? builder : builder.cookie(session);
    }

    /** 오늘(KST) 경기 한 행. */
    private long game(long home, long away, Instant startsAt, String status) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO tb_games (season_year, game_date, starts_at, home_team_id, away_team_id, double_header_no,
                                              status, created_at, updated_at)
                        VALUES (:season, :date, :startsAt, :home, :away, 0, :status, :now, :now)""")
                .param("season", KoreaTime.dateOf(startsAt).getYear())
                .param("date", KoreaTime.dateOf(startsAt))
                .param("startsAt", LocalDateTime.ofInstant(startsAt, ZoneOffset.UTC))
                .param("home", home)
                .param("away", away)
                .param("status", status)
                .param("now", LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC))
                .update(keys);
        long id = keys.getKey().longValue();
        gameIds.add(id);
        return id;
    }

    private long startedGame(long home, long away) {
        return game(home, away, clock.instant().minus(Duration.ofHours(3)), "IN_PROGRESS");
    }

    // ---- 권한 ----

    @Test
    @DisplayName("로그인하지 않으면 401, 일반 사용자면 403 FORBIDDEN 이고 경기는 그대로다")
    void requiresAdmin() throws Exception {
        long gameId = startedGame(LG, OB);
        String body = "{\"status\":\"FINAL\",\"homeScore\":5,\"awayScore\":4}";

        mvc.perform(resultRequest(gameId, null, body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(resultRequest(gameId, loginAs(newUser(false)), body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(jdbc.sql("SELECT status FROM tb_games WHERE id = :id").param("id", gameId)
                .query(String.class).single()).isEqualTo("IN_PROGRESS");
    }

    @Test
    @DisplayName("운영자 권한을 DB 에서 빼면 같은 세션의 다음 요청부터 403")
    void roleIsReadPerRequest() throws Exception {
        User admin = newUser(true);
        Cookie session = loginAs(admin);
        long notFound = Long.MAX_VALUE;
        mvc.perform(resultRequest(notFound, session, "{\"status\":\"CANCELED\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GAME_NOT_FOUND"));

        setRole(admin, "USER");

        mvc.perform(resultRequest(notFound, session, "{\"status\":\"CANCELED\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    // ---- 정산 ----

    @Test
    @DisplayName("운영자가 FINAL 을 넣으면 바로 정산해 새 기준가·주당 배당을 주고, 감사 기록을 남긴다. 다시 넣으면 409 ALREADY_SETTLED")
    void adminSettles() throws Exception {
        User admin = newUser(true);
        Cookie session = loginAs(admin);
        long gameId = startedGame(LG, OB);
        String body = "{\"status\":\"FINAL\",\"homeScore\":5,\"awayScore\":4}";

        mvc.perform(resultRequest(gameId, session, body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gameId").value(gameId))
                .andExpect(jsonPath("$.status").value("FINAL"))
                .andExpect(jsonPath("$.settled").value(true))
                .andExpect(jsonPath("$.homePrice").value(10_200))
                .andExpect(jsonPath("$.awayPrice").value(9_800))
                .andExpect(jsonPath("$.dividendPerShare").value(20));

        Map<String, Object> audit = jdbc.sql("SELECT * FROM tb_admin_audit_logs WHERE target_id = :id")
                .param("id", gameId).query().singleRow();
        assertThat(audit).containsEntry("admin_user_id", admin.getId())
                .containsEntry("action", "GAME_RESULT_INPUT")
                .containsEntry("ip", "127.0.0.1");
        assertThat((String) audit.get("detail")).contains("\"after\":{\"status\":\"FINAL\",\"homeScore\":5,\"awayScore\":4");
        assertThat(jdbc.sql("SELECT source FROM tb_settlements WHERE game_id = :id").param("id", gameId)
                .query(String.class).single()).isEqualTo("ADMIN");

        mvc.perform(resultRequest(gameId, session, body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_SETTLED"));
    }

    @Test
    @DisplayName("취소를 넣으면 정산하지 않고 200(settled=false, 가격·배당 null)")
    void adminCancels() throws Exception {
        Cookie session = loginAs(newUser(true));
        long gameId = startedGame(SSG, KT);

        mvc.perform(resultRequest(gameId, session, "{\"status\":\"CANCELED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"))
                .andExpect(jsonPath("$.settled").value(false))
                .andExpect(jsonPath("$.homePrice").value(nullValue()))
                .andExpect(jsonPath("$.dividendPerShare").value(nullValue()));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_settlements WHERE game_id = :id").param("id", gameId)
                .query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("점수가 없거나 음수면 400 INVALID_SCORE, 시작 전 경기는 409 GAME_NOT_STARTED, 없는 경기는 404")
    void rejectsInvalidInput() throws Exception {
        Cookie session = loginAs(newUser(true));
        long started = startedGame(LG, OB);
        long future = game(SSG, KT, clock.instant().plus(Duration.ofHours(2)), "SCHEDULED");

        mvc.perform(resultRequest(started, session, "{\"status\":\"FINAL\",\"homeScore\":5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SCORE"));
        mvc.perform(resultRequest(started, session, "{\"status\":\"FINAL\",\"homeScore\":-1,\"awayScore\":2}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SCORE"));
        mvc.perform(resultRequest(started, session, "{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SCORE"));
        mvc.perform(resultRequest(future, session, "{\"status\":\"FINAL\",\"homeScore\":1,\"awayScore\":0}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GAME_NOT_STARTED"));
        mvc.perform(resultRequest(Long.MAX_VALUE, session, "{\"status\":\"FINAL\",\"homeScore\":1,\"awayScore\":0}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("GAME_NOT_FOUND"));
        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_settlements WHERE game_id IN (:ids)")
                .param("ids", List.of(started, future)).query(Long.class).single()).isZero();
    }
}
