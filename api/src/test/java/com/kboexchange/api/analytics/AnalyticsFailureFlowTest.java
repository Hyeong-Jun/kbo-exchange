package com.kboexchange.api.analytics;

import com.kboexchange.analytics.event.repository.ConsentReader;
import com.kboexchange.analytics.event.repository.EventRawRepository;
import com.kboexchange.analytics.usage.service.UsageDeduplicator;
import com.kboexchange.analytics.usage.service.UsageEventBuffer;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.auth.security.SessionAuthenticator;
import com.kboexchange.domain.user.domain.User;
import com.kboexchange.domain.user.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 분석 저장이 실패해도 조회와 주문은 성공해야 한다(CLAUDE.md '도메인 규칙', docs/analytics-design.md '테스트').
 * 동의 확인과 원본 저장에 DB 오류를 넣는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AnalyticsFailureFlowTest {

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

    @MockitoBean
    private ConsentReader consentReader;
    @MockitoBean
    private EventRawRepository eventRawRepository;

    private final List<Long> userIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        buffer.clear();
        deduplicator.clear();
    }

    @AfterEach
    void cleanUp() {
        for (Long id : userIds) {
            jdbc.sql("UPDATE tb_users SET last_league_id = NULL WHERE id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_leagues WHERE owner_user_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", id).update();
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Cookie login() {
        User user = userRepository.save(User.signUp("test-" + UUID.randomUUID(), clock.instant()));
        userIds.add(user.getId());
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
        Cookie xsrf = csrf.getResponse().getCookie("XSRF-TOKEN");
        return builder.cookie(xsrf, session).header("X-XSRF-TOKEN", xsrf.getValue()).contentType(MediaType.APPLICATION_JSON);
    }

    /** 리그를 만들고 매수 한 건을 넣은 뒤 조회 API 세 개를 부른다. 모두 성공해야 한다. */
    private void readAndOrder() throws Exception {
        Cookie me = login();
        long leagueId = objectMapper.readTree(mvc.perform(withCsrf(post("/api/leagues"), me)
                        .content("{\"name\":\"장애 테스트\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8))
                .get("leagueId").asLong();
        String clientOrderId = UUID.randomUUID().toString();
        mvc.perform(withCsrf(post("/api/orders"), me).content("{\"leagueId\":" + leagueId
                        + ",\"teamId\":1,\"side\":\"BUY\",\"qty\":1,\"clientOrderId\":\"" + clientOrderId + "\"}"))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/teams/1").param("leagueId", String.valueOf(leagueId)).param("from", "list").cookie(me))
                .andExpect(status().isOk());
        mvc.perform(get("/api/leagues/" + leagueId + "/ranking").cookie(me)).andExpect(status().isOk());
        mvc.perform(get("/api/leagues/" + leagueId).cookie(me)).andExpect(status().isOk());
        mvc.perform(get("/api/me/activity").param("leagueId", String.valueOf(leagueId)).cookie(me))
                .andExpect(status().isOk());

        assertThat(jdbc.sql("SELECT COUNT(*) FROM tb_orders WHERE client_order_id = :c AND status = 'FILLED'")
                .param("c", clientOrderId).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("동의 확인에서 DB 오류가 나도 조회는 200, 주문은 커밋된다")
    void consentLookupFails() throws Exception {
        Mockito.when(consentReader.isTrackingAllowed(anyLong())).thenThrow(new IllegalStateException("분석 DB 장애"));

        readAndOrder();
    }

    @Test
    @DisplayName("원본 저장에서 DB 오류가 나도 조회는 200 이고, 저장 스레드는 예외 없이 버린 수만 센다")
    void rawInsertFails() throws Exception {
        Mockito.when(consentReader.isTrackingAllowed(anyLong())).thenReturn(true);
        Mockito.doThrow(new IllegalStateException("분석 DB 장애")).when(eventRawRepository).insertAll(anyList());

        readAndOrder();

        assertThat(buffer.size()).isPositive();
        assertThatCode(buffer::flushNow).doesNotThrowAnyException();
        assertThat(buffer.size()).isZero();
    }
}
