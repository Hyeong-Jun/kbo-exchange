package com.kboexchange.api.analytics;

import com.kboexchange.analytics.purge.service.AnalyticsPurgeService;
import com.kboexchange.analytics.usage.service.UsageDeduplicator;
import com.kboexchange.analytics.usage.service.UsageEventBuffer;
import com.kboexchange.api.analytics.service.AnalyticsRateLimits;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.auth.security.SessionAuthenticator;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import java.time.Instant;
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
 * 분석 API 계약(docs/api/analytics.md)을 실제 세션 저장소와 테스트 DB 위에서 확인한다.
 * 수집 2개, 동의 GET/PUT, @TrackUsage 가 붙은 조회, 내 활동, 관리자 분석.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AnalyticsFlowTest {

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
    @Autowired
    private UsageEventBuffer buffer;
    @Autowired
    private UsageDeduplicator deduplicator;
    @Autowired
    private AnalyticsRateLimits rateLimits;
    @Autowired
    private AnalyticsPurgeService purgeService;

    private final List<Long> userIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        buffer.flushNow();
        deduplicator.clear();
        rateLimits.clear();
    }

    @AfterEach
    void cleanUp() {
        for (Long id : userIds) {
            for (String table : List.of("tb_event_raw", "tb_user_identity", "tb_user_daily_activity", "tb_user_team_daily")) {
                jdbc.sql("DELETE FROM " + table + " WHERE user_id = :id").param("id", id).update();
            }
            jdbc.sql("DELETE FROM tb_admin_audit_logs WHERE admin_user_id = :id").param("id", id).update();
            jdbc.sql("UPDATE tb_users SET last_league_id = NULL WHERE id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_leagues WHERE owner_user_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", id).update();
        }
    }

    // ---- 도우미 ----

    private User newUser(String consent) {
        User user = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        userIds.add(user.getId());
        if (consent != null) {
            jdbc.sql("INSERT INTO tb_analytics_consent (user_id, state, changed_at) VALUES (:id, :s, UTC_TIMESTAMP(6))")
                    .param("id", user.getId()).param("s", consent).update();
        }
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
        return new Cookie("SESSION", Base64.getEncoder().encodeToString(session.getId().getBytes(StandardCharsets.UTF_8)));
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder builder, Cookie session) throws Exception {
        MvcResult csrf = mvc.perform(get("/api/auth/csrf")).andExpect(status().isNoContent()).andReturn();
        Cookie xsrf = csrf.getResponse().getCookie(XSRF_COOKIE);
        builder.cookie(xsrf).header(XSRF_HEADER, xsrf.getValue()).contentType(MediaType.APPLICATION_JSON);
        return session == null ? builder : builder.cookie(session);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static String pageViewBatch(String eventId) {
        Instant now = Instant.now();
        return """
                {"sentAt":"%s","events":[
                  {"eventId":"%s","name":"page_view","anonId":"%s","screen":"home","clientTs":"%s",
                   "props":{"screen":"home"},"appVersion":"0.1.0","platform":"web","preLogin":false},
                  {"eventId":"%s","name":"team_view","screen":"home","clientTs":"%s","props":{}}
                ],"userId":999}
                """.formatted(now, eventId, UUID.randomUUID(), now, UUID.randomUUID(), now);
    }

    /** 한도는 분 단위 고정 창이라, 분이 끝나 가면 다음 분까지 기다렸다가 센다. */
    private static void awaitFreshMinute() throws InterruptedException {
        int second = java.time.LocalTime.now().getSecond();
        if (second >= 45) {
            Thread.sleep((60 - second) * 1000L + 200);
        }
    }

    private long createLeague(Cookie session) throws Exception {
        return json(mvc.perform(withCsrf(post("/api/leagues"), session).content("{\"name\":\"분석 테스트\"}"))
                .andExpect(status().isCreated()).andReturn()).get("leagueId").asLong();
    }

    private long count(String sql, long userId) {
        return jdbc.sql(sql).param(1, userId).query(Long.class).single();
    }

    // ---- POST /api/events ----

    @Test
    @DisplayName("수집: 로그인 없으면 401, CSRF 없으면 403, 정상이면 200 과 accepted·rejected·consent")
    void ingest() throws Exception {
        User user = newUser("ON");
        Cookie session = loginAs(user);
        String eventId = UUID.randomUUID().toString();

        mvc.perform(withCsrf(post("/api/events"), null).content(pageViewBatch(eventId)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/events").cookie(session).contentType(MediaType.APPLICATION_JSON)
                        .content(pageViewBatch(eventId)))
                .andExpect(status().isForbidden());

        mvc.perform(withCsrf(post("/api/events"), session).content(pageViewBatch(eventId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(1))
                .andExpect(jsonPath("$.rejected.length()").value(1))
                .andExpect(jsonPath("$.rejected[0].reason").value("UNKNOWN_EVENT"))
                .andExpect(jsonPath("$.consent").value("ON"));

        // 본문의 userId 는 읽지 않고 세션 사용자로 저장한다
        assertThat(count("SELECT COUNT(*) FROM tb_event_raw WHERE user_id = ?", user.getId())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM tb_user_identity WHERE user_id = ?", user.getId())).isEqualTo(1);
    }

    @Test
    @DisplayName("수집: 동의 OFF 면 저장하지 않고 consent OFF, 묶음이 틀리면 400 INVALID_BATCH, 1분 30번 넘으면 429")
    void ingestLimits() throws Exception {
        Cookie off = loginAs(newUser("OFF"));
        mvc.perform(withCsrf(post("/api/events"), off).content(pageViewBatch(UUID.randomUUID().toString())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accepted").value(0))
                .andExpect(jsonPath("$.consent").value("OFF"));

        Cookie session = loginAs(newUser("ON"));
        awaitFreshMinute();
        mvc.perform(withCsrf(post("/api/events"), session).content("not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_BATCH"));

        for (int i = 0; i < 29; i++) { // 위에서 1번 썼다
            mvc.perform(withCsrf(post("/api/events"), session).content("{\"sentAt\":\"" + Instant.now() + "\",\"events\":[]}"))
                    .andExpect(status().isOk());
        }
        mvc.perform(withCsrf(post("/api/events"), session).content("{\"sentAt\":\"" + Instant.now() + "\",\"events\":[]}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }

    // ---- POST /api/events/signup ----

    private long signupCount(String step, String reason) {
        return jdbc.sql("""
                        SELECT COALESCE(SUM(cnt), 0) FROM tb_signup_funnel_daily
                        WHERE kst_day = :day AND step = :step AND reason = :reason
                        """)
                .param("day", KoreaTime.dateOf(clock.instant())).param("step", step).param("reason", reason)
                .query(Long.class).single();
    }

    @Test
    @DisplayName("가입 전 이탈: 로그인 없이 204, CSRF 없으면 403, 모르는 단계는 400, IP 당 1분 10번까지만 센다")
    void signupDropoff() throws Exception {
        long before = signupCount("SIGNUP_FAIL", "kakao_cancel");

        mvc.perform(post("/api/events/signup").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"step\":\"fail\",\"reason\":\"kakao_cancel\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(withCsrf(post("/api/events/signup"), null).content("{\"step\":\"done\"}"))
                .andExpect(status().isBadRequest());
        awaitFreshMinute();
        for (int i = 0; i < 12; i++) {
            mvc.perform(withCsrf(post("/api/events/signup"), null).content("{\"step\":\"fail\",\"reason\":\"kakao_cancel\"}"))
                    .andExpect(status().isNoContent());
        }

        assertThat(signupCount("SIGNUP_FAIL", "kakao_cancel") - before).isEqualTo(10);
    }

    // ---- 동의 ----

    @Test
    @DisplayName("동의: 행이 없으면 OFF·changedAt null, 같은 값으로 바꾸면 changedAt 그대로, OFF 로 바꾸면 삭제 대기")
    void consent() throws Exception {
        Cookie session = loginAs(newUser(null));

        mvc.perform(get("/api/me/analytics-consent").cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("OFF"))
                .andExpect(jsonPath("$.changedAt").isEmpty())
                .andExpect(jsonPath("$.deletionPending").value(false));

        JsonNode on = json(mvc.perform(withCsrf(put("/api/me/analytics-consent"), session).content("{\"state\":\"ON\"}"))
                .andExpect(status().isOk()).andReturn());
        assertThat(on.get("state").asString()).isEqualTo("ON");
        JsonNode again = json(mvc.perform(withCsrf(put("/api/me/analytics-consent"), session).content("{\"state\":\"ON\"}"))
                .andExpect(status().isOk()).andReturn());
        assertThat(again.get("changedAt").asString()).isEqualTo(on.get("changedAt").asString());

        mvc.perform(withCsrf(put("/api/me/analytics-consent"), session).content("{\"state\":\"OFF\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("OFF"))
                .andExpect(jsonPath("$.deletionPending").value(true));
        mvc.perform(withCsrf(put("/api/me/analytics-consent"), session).content("{\"state\":\"MAYBE\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/me/analytics-consent")).andExpect(status().isUnauthorized());
    }

    // ---- @TrackUsage ----

    @Test
    @DisplayName("구단 상세 조회는 team_view(team_code, from) 한 행을 남기고, 철회 직후에는 남기지 않으며, 다음 날 삭제로 0행이 된다")
    void teamViewTrackedAndStopsAfterRevoke() throws Exception {
        User user = newUser("ON");
        Cookie session = loginAs(user);
        String leagueId = String.valueOf(createLeague(session));

        mvc.perform(get("/api/teams/1").param("leagueId", leagueId).param("from", "ranking").cookie(session))
                .andExpect(status().isOk());
        buffer.flushNow();

        assertThat(jdbc.sql("""
                        SELECT CONCAT(JSON_VALUE(props, '$.team_code'), '/', JSON_VALUE(props, '$.from'))
                        FROM tb_event_raw WHERE user_id = :id AND name = 'team_view' AND source = 'server'
                        """)
                .param("id", user.getId()).query(String.class).list()).containsExactly("LG/ranking");

        mvc.perform(withCsrf(put("/api/me/analytics-consent"), session).content("{\"state\":\"OFF\"}"))
                .andExpect(status().isOk());
        deduplicator.clear();
        mvc.perform(get("/api/teams/2").param("leagueId", leagueId).cookie(session)).andExpect(status().isOk());
        buffer.flushNow();
        assertThat(count("SELECT COUNT(*) FROM tb_event_raw WHERE user_id = ? AND JSON_VALUE(props, '$.team_code') = 'OB'",
                user.getId())).isZero();

        purgeService.purgeRevoked();
        assertThat(count("SELECT COUNT(*) FROM tb_event_raw WHERE user_id = ?", user.getId())).isZero();
    }

    @Test
    @DisplayName("모르는 from 값은 속성에서만 빠지고 조회는 200")
    void unknownFromIsDropped() throws Exception {
        User user = newUser("ON");
        Cookie session = loginAs(user);
        String leagueId = String.valueOf(createLeague(session));
        mvc.perform(get("/api/teams/3").param("leagueId", leagueId).param("from", "<script>").cookie(session))
                .andExpect(status().isOk());
        buffer.flushNow();

        assertThat(jdbc.sql("SELECT CAST(props AS CHAR) FROM tb_event_raw WHERE user_id = :id")
                .param("id", user.getId()).query(String.class).list()).containsExactly("{\"team_code\":\"SSG\"}");
    }

    // ---- 내 활동 ----

    @Test
    @DisplayName("내 활동: 멤버가 아니면 403, 멤버면 200 과 계약 필드, 동의 OFF 면 분석 필드는 null")
    void myActivity() throws Exception {
        User user = newUser("OFF");
        Cookie session = loginAs(user);
        long leagueId = createLeague(session);
        Cookie stranger = loginAs(newUser("ON"));

        mvc.perform(get("/api/me/activity").param("leagueId", String.valueOf(leagueId)).cookie(stranger))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_LEAGUE_MEMBER"));
        mvc.perform(get("/api/me/activity").param("leagueId", String.valueOf(leagueId)).cookie(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.season").value(KoreaTime.dateOf(clock.instant()).getYear()))
                .andExpect(jsonPath("$.league.leagueId").value(leagueId))
                .andExpect(jsonPath("$.league.memberCount").value(1))
                .andExpect(jsonPath("$.trades.total").value(0))
                .andExpect(jsonPath("$.returnSeries").isArray())
                .andExpect(jsonPath("$.topBoughtTeams").isArray())
                .andExpect(jsonPath("$.activeDays").isEmpty())
                .andExpect(jsonPath("$.topViewedTeam").isEmpty())
                .andExpect(jsonPath("$.analyticsConsent").value("OFF"));
        mvc.perform(get("/api/me/activity").cookie(session)).andExpect(status().isBadRequest());
    }

    // ---- 관리자 분석 ----

    @Test
    @DisplayName("관리자 분석: 일반 사용자 403, 운영자 200 과 감사 기록(ANALYTICS_VIEW), 모르는 기간은 400")
    void adminAnalytics() throws Exception {
        User admin = newUser("ON");
        jdbc.sql("UPDATE tb_users SET role = 'ADMIN' WHERE id = :id").param("id", admin.getId()).update();
        Cookie adminSession = loginAs(admin);

        mvc.perform(get("/api/admin/analytics").cookie(loginAs(newUser("ON")))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/analytics").param("range", "12w").cookie(adminSession))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.range").value("12w"))
                .andExpect(jsonPath("$.summary.dau.value").isNumber())
                .andExpect(jsonPath("$.summary.d7.display").isString())
                .andExpect(jsonPath("$.funnel.steps.length()").value(5))
                .andExpect(jsonPath("$.signupDropoff.start").isNumber())
                .andExpect(jsonPath("$.ingest.rejected").isMap())
                .andExpect(jsonPath("$.retention.rows").isArray())
                .andExpect(jsonPath("$.featureUsage").isArray())
                .andExpect(jsonPath("$.gameDay.days.length()").value(14));
        mvc.perform(get("/api/admin/analytics").param("range", "1y").cookie(adminSession))
                .andExpect(status().isBadRequest());

        List<String> details = jdbc.sql("""
                        SELECT CONCAT(action, ' ', target_type, ' ', CAST(detail AS CHAR)) FROM tb_admin_audit_logs
                        WHERE admin_user_id = :id
                        """)
                .param("id", admin.getId()).query(String.class).list();
        assertThat(details).singleElement().satisfies(d -> {
            assertThat(d).startsWith("ANALYTICS_VIEW SCREEN ");
            assertThat(d).contains("ADM-01").contains("12w");
        });
    }
}
