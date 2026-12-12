package com.kboexchange.api.auth;

import com.kboexchange.api.auth.security.SessionKeys;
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
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 가입·로그인 API 계약(docs/api/auth.md)을 실제 세션 저장소(tb_spring_session)와 테스트 DB 위에서 확인한다.
 *
 * <ul>
 *   <li>카카오 콜백은 외부 서비스가 필요해 부르지 않고, 콜백이 남기는 '가입 대기 세션'을 세션 저장소에 직접 만들어 이어 간다.</li>
 *   <li>CSRF는 프런트와 같은 방식으로 한다: GET /api/auth/csrf 로 받은 XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더로 보낸다.
 *       spring-security-test 의 csrf() 는 CSRF 저장소를 세션 기반으로 바꿔 버려 쓰지 않는다.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthFlowTest {

    private static final String SESSION_COOKIE = "SESSION";
    private static final String XSRF_COOKIE = "XSRF-TOKEN";
    private static final String XSRF_HEADER = "X-XSRF-TOKEN";
    private static final String TERMS_VERSION = "2026-12-01";
    /** 가짜 닉네임. 실명을 쓰지 않는다. */
    private static final String NICKNAME = "야구광";
    private static final String INVALID_NICKNAME_MESSAGE = "닉네임은 한글·영문·숫자 2~10자로 정해 주세요.";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private SessionRepository<? extends Session> sessionRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private LoginLogRepository loginLogRepository;

    private final String kakaoId = "test-" + UUID.randomUUID();

    @AfterEach
    void cleanUp() {
        userRepository.findByKakaoId(kakaoId).ifPresent(user -> {
            loginLogRepository.deleteAll(loginLogRepository.findByUserIdOrderByLoggedInAtDesc(user.getId()));
            userRepository.delete(user);
        });
    }

    // ---- 도우미 ----

    /** 카카오 콜백이 남기는 상태를 그대로 만든다: 인증 없이 PENDING_KAKAO_ID 만 있는 세션. */
    private Cookie pendingSignupSession() {
        return sessionWith(SessionKeys.PENDING_KAKAO_ID, kakaoId);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Cookie sessionWith(String name, Object value) {
        SessionRepository repo = sessionRepository;
        Session session = repo.createSession();
        session.setAttribute(name, value);
        repo.save(session);
        return new Cookie(SESSION_COOKIE, encodeSessionId(session.getId()));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void putSessionAttribute(Cookie sessionCookie, String name, Object value) {
        SessionRepository repo = sessionRepository;
        Session session = repo.findById(decodeSessionId(sessionCookie.getValue()));
        session.setAttribute(name, value);
        repo.save(session);
    }

    private static String encodeSessionId(String id) {
        return Base64.getEncoder().encodeToString(id.getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeSessionId(String cookieValue) {
        return new String(Base64.getDecoder().decode(cookieValue), StandardCharsets.UTF_8);
    }

    /** 프런트가 하는 일: XSRF-TOKEN 쿠키를 받아 둔다. */
    private Cookie xsrfCookie() throws Exception {
        MvcResult result = mvc.perform(get("/api/auth/csrf")).andExpect(status().isNoContent()).andReturn();
        Cookie cookie = result.getResponse().getCookie(XSRF_COOKIE);
        assertThat(cookie).as("XSRF-TOKEN 쿠키").isNotNull();
        return cookie;
    }

    /** 상태를 바꾸는 요청: 세션 쿠키 + XSRF 쿠키 + 같은 값의 헤더. */
    private MockHttpServletRequestBuilder postWithCsrf(String path, Cookie sessionCookie) throws Exception {
        return withCsrf(post(path), sessionCookie);
    }

    private MockHttpServletRequestBuilder putWithCsrf(String path, Cookie sessionCookie) throws Exception {
        return withCsrf(put(path), sessionCookie);
    }

    private MockHttpServletRequestBuilder withCsrf(MockHttpServletRequestBuilder request, Cookie sessionCookie)
            throws Exception {
        Cookie xsrf = xsrfCookie();
        MockHttpServletRequestBuilder builder = request
                .cookie(xsrf)
                .header(XSRF_HEADER, xsrf.getValue())
                .contentType(MediaType.APPLICATION_JSON);
        return sessionCookie == null ? builder : builder.cookie(sessionCookie);
    }

    private static Cookie sessionCookieAfter(MvcResult result, Cookie fallback) {
        Cookie changed = result.getResponse().getCookie(SESSION_COOKIE);
        return changed != null && !changed.getValue().isEmpty() ? changed : fallback;
    }

    private static String signupBody(boolean age, boolean terms, boolean privacy, boolean analytics, String version) {
        return signupBodyWithNickname("\"" + NICKNAME + "\"", age, terms, privacy, analytics, version);
    }

    /** nicknameJson 은 JSON 값 그대로("\"야구광\"", null 등). 키 자체를 빼려면 null 이 아니라 별도 본문을 쓴다. */
    private static String signupBodyWithNickname(String nicknameJson, boolean age, boolean terms, boolean privacy,
                                                 boolean analytics, String version) {
        return """
                {"nickname":%s,"agreements":{"age":%s,"terms":%s,"privacy":%s,"analytics":%s},"termsVersion":"%s"}
                """.formatted(nicknameJson, age, terms, privacy, analytics, version);
    }

    private MvcResult signUpOk(Cookie pending, boolean analytics) throws Exception {
        return mvc.perform(postWithCsrf("/api/signup", pending)
                        .content(signupBody(true, true, true, analytics, TERMS_VERSION)))
                .andExpect(status().isCreated())
                .andReturn();
    }

    // ---- 인증 보조 ----

    @Test
    @DisplayName("로그인하지 않은 GET /api/me 는 302가 아니라 401 JSON이다")
    void meWithoutLoginIs401Json() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").isString());
    }

    @Test
    @DisplayName("GET /api/auth/csrf 는 HttpOnly 아닌 XSRF-TOKEN 쿠키를 내린다")
    void csrfEndpointSetsCookie() throws Exception {
        Cookie cookie = xsrfCookie();

        assertThat(cookie.getValue()).isNotBlank();
        assertThat(cookie.isHttpOnly()).isFalse();
        assertThat(cookie.getPath()).isEqualTo("/");
    }

    @Test
    @DisplayName("GET /api/auth/kakao 는 카카오 인가 페이지로 302 보낸다(client_id, redirect_uri 포함)")
    void kakaoAuthorizationRedirectsToKakao() throws Exception {
        MvcResult result = mvc.perform(get("/api/auth/kakao"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String location = URLDecoder.decode(result.getResponse().getHeader("Location"), StandardCharsets.UTF_8);
        assertThat(location).startsWith("https://kauth.kakao.com/oauth/authorize");
        assertThat(location).contains("client_id=test-client-id");
        assertThat(location).contains("redirect_uri=http://localhost:3000/api/auth/callback/kakao");
        assertThat(location).contains("response_type=code");
    }

    @Test
    @DisplayName("GET /api/auth/signup-state 같은 다른 /api/auth 경로는 카카오 인가로 오해하지 않는다")
    void otherAuthPathsAreNotTreatedAsRegistrationIds() throws Exception {
        mvc.perform(get("/api/auth/signup-state"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(false));
    }

    @Test
    @DisplayName("가입 대기 세션이면 signup-state 가 pending=true 와 약관 버전을 준다")
    void signupStateShowsPendingWithTermsVersion() throws Exception {
        mvc.perform(get("/api/auth/signup-state").cookie(pendingSignupSession()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pending").value(true))
                .andExpect(jsonPath("$.termsVersion").value(TERMS_VERSION));
    }

    // ---- 가입 ----

    @Test
    @DisplayName("가입 대기 세션 + 닉네임 + 필수 동의 → 201, 그 세션으로 GET /api/me 200(앞뒤 공백을 자른 닉네임), 로그인 기록 1건")
    void signupThenMe() throws Exception {
        Cookie pending = pendingSignupSession();

        MvcResult signup = mvc.perform(postWithCsrf("/api/signup", pending)
                        .content(signupBodyWithNickname("\"  " + NICKNAME + " \"", true, true, true, false,
                                TERMS_VERSION)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").isNumber())
                .andExpect(jsonPath("$.next").value("/leagues/new"))
                .andReturn();

        Cookie loggedIn = sessionCookieAfter(signup, pending);
        mvc.perform(get("/api/me").cookie(loggedIn))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analyticsConsent").value("OFF"))
                .andExpect(jsonPath("$.isInternal").value(false))
                .andExpect(jsonPath("$.nickname").value(NICKNAME));

        Long userId = userRepository.findByKakaoId(kakaoId).orElseThrow().getId();
        assertThat(loginLogRepository.findByUserIdOrderByLoggedInAtDesc(userId)).hasSize(1);

        // 가입이 끝난 세션은 더 이상 가입 대기가 아니다.
        mvc.perform(get("/api/auth/signup-state").cookie(loggedIn))
                .andExpect(jsonPath("$.pending").value(false));
    }

    @Test
    @DisplayName("로그인하면 세션 ID가 바뀐다(세션 고정 방어)")
    void loginChangesSessionId() throws Exception {
        Cookie pending = pendingSignupSession();

        MvcResult signup = signUpOk(pending, false);

        Cookie after = signup.getResponse().getCookie(SESSION_COOKIE);
        assertThat(after).isNotNull();
        assertThat(after.getValue()).isNotEqualTo(pending.getValue());
    }

    @Test
    @DisplayName("초대 링크로 들어온 사람은 가입 뒤 next 가 그 경로다")
    void signupReturnsRememberedNext() throws Exception {
        Cookie pending = pendingSignupSession();
        putSessionAttribute(pending, SessionKeys.AUTH_NEXT, "/leagues/join/abc123");

        mvc.perform(postWithCsrf("/api/signup", pending)
                        .content(signupBody(true, true, true, true, TERMS_VERSION)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.next").value("/leagues/join/abc123"));
    }

    @Test
    @DisplayName("사용 통계에 동의하면 /api/me 의 analyticsConsent 가 ON 이다")
    void analyticsConsentOnIsVisibleInMe() throws Exception {
        Cookie pending = pendingSignupSession();
        MvcResult signup = signUpOk(pending, true);

        mvc.perform(get("/api/me").cookie(sessionCookieAfter(signup, pending)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analyticsConsent").value("ON"));
    }

    @Test
    @DisplayName("필수 동의가 빠지면 400 REQUIRED_AGREEMENT_MISSING 이고 계정이 생기지 않는다")
    void signupRejectsMissingRequiredAgreement() throws Exception {
        mvc.perform(postWithCsrf("/api/signup", pendingSignupSession())
                        .content(signupBody(true, true, false, false, TERMS_VERSION)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("REQUIRED_AGREEMENT_MISSING"));

        assertThat(userRepository.existsByKakaoId(kakaoId)).isFalse();
    }

    @Test
    @DisplayName("가입 대기 세션이 없으면 401 SIGNUP_SESSION_MISSING")
    void signupWithoutPendingSessionIs401() throws Exception {
        mvc.perform(postWithCsrf("/api/signup", null)
                        .content(signupBody(true, true, true, false, TERMS_VERSION)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SIGNUP_SESSION_MISSING"));
    }

    @Test
    @DisplayName("약관 버전이 다르면 409 TERMS_VERSION_OUTDATED")
    void signupWithOutdatedTermsVersionIs409() throws Exception {
        mvc.perform(postWithCsrf("/api/signup", pendingSignupSession())
                        .content(signupBody(true, true, true, false, "2020-01-01")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TERMS_VERSION_OUTDATED"));
    }

    @Test
    @DisplayName("동의 값이 빠진 본문은 400 INVALID_REQUEST")
    void signupWithMalformedBodyIs400() throws Exception {
        mvc.perform(postWithCsrf("/api/signup", pendingSignupSession())
                        .content("{\"agreements\":{\"age\":true},\"termsVersion\":\"2026-12-01\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    @DisplayName("닉네임이 빠지거나 null 인 본문은 400 INVALID_REQUEST 이고 계정이 생기지 않는다")
    void signupWithoutNicknameIs400InvalidRequest() throws Exception {
        mvc.perform(postWithCsrf("/api/signup", pendingSignupSession())
                        .content("{\"agreements\":{\"age\":true,\"terms\":true,\"privacy\":true,\"analytics\":false},"
                                + "\"termsVersion\":\"" + TERMS_VERSION + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(postWithCsrf("/api/signup", pendingSignupSession())
                        .content(signupBodyWithNickname("null", true, true, true, false, TERMS_VERSION)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

        assertThat(userRepository.existsByKakaoId(kakaoId)).isFalse();
    }

    @Test
    @DisplayName("닉네임이 규칙에 맞지 않으면 400 INVALID_NICKNAME(안내 문구 포함)이고 계정이 생기지 않는다")
    void signupWithInvalidNicknameIs400() throws Exception {
        for (String nickname : new String[]{"\"야구 광\"", "\"ㅋㅋ\"", "\"야\"", "\"가나다라마바사아자차카\"", "\"\"", "\"   \""}) {
            mvc.perform(postWithCsrf("/api/signup", pendingSignupSession())
                            .content(signupBodyWithNickname(nickname, true, true, true, false, TERMS_VERSION)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_NICKNAME"))
                    .andExpect(jsonPath("$.message").value(INVALID_NICKNAME_MESSAGE));
        }

        assertThat(userRepository.existsByKakaoId(kakaoId)).isFalse();
    }

    // ---- 닉네임 변경(MY-01 ⑤) ----

    @Test
    @DisplayName("PUT /api/me/nickname 은 앞뒤 공백을 잘라 저장하고 200 { nickname } 을 주며, GET /api/me 에 바로 보인다")
    void changeNickname() throws Exception {
        Cookie pending = pendingSignupSession();
        Cookie loggedIn = sessionCookieAfter(signUpOk(pending, false), pending);

        mvc.perform(putWithCsrf("/api/me/nickname", loggedIn).content("{\"nickname\":\" Tigers7  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("Tigers7"));

        mvc.perform(get("/api/me").cookie(loggedIn))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nickname").value("Tigers7"));
        assertThat(userRepository.findByKakaoId(kakaoId).orElseThrow().getNickname()).isEqualTo("Tigers7");
    }

    @Test
    @DisplayName("PUT /api/me/nickname: 규칙 위반은 400 INVALID_NICKNAME, 값 없음은 400 INVALID_REQUEST 이고 닉네임은 그대로다")
    void changeNicknameRejectsInvalid() throws Exception {
        Cookie pending = pendingSignupSession();
        Cookie loggedIn = sessionCookieAfter(signUpOk(pending, false), pending);

        for (String body : new String[]{"{\"nickname\":\"ㅋㅋ\"}", "{\"nickname\":\"야구광!\"}",
                "{\"nickname\":\"가나다라마바사아자차카\"}", "{\"nickname\":\"\"}"}) {
            mvc.perform(putWithCsrf("/api/me/nickname", loggedIn).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_NICKNAME"))
                    .andExpect(jsonPath("$.message").value(INVALID_NICKNAME_MESSAGE));
        }
        for (String body : new String[]{"{}", "{\"nickname\":null}"}) {
            mvc.perform(putWithCsrf("/api/me/nickname", loggedIn).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }

        mvc.perform(get("/api/me").cookie(loggedIn)).andExpect(jsonPath("$.nickname").value(NICKNAME));
    }

    @Test
    @DisplayName("PUT /api/me/nickname: 로그인하지 않으면 401, CSRF 토큰이 없으면 403 이고 닉네임은 그대로다")
    void changeNicknameRequiresLoginAndCsrf() throws Exception {
        mvc.perform(putWithCsrf("/api/me/nickname", null).content("{\"nickname\":\"Tigers7\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        Cookie pending = pendingSignupSession();
        Cookie loggedIn = sessionCookieAfter(signUpOk(pending, false), pending);
        mvc.perform(put("/api/me/nickname")
                        .cookie(loggedIn)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nickname\":\"Tigers7\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(userRepository.findByKakaoId(kakaoId).orElseThrow().getNickname()).isEqualTo(NICKNAME);
    }

    @Test
    @DisplayName("CSRF 토큰 없는 POST 는 403 JSON")
    void postWithoutCsrfIs403() throws Exception {
        mvc.perform(post("/api/signup")
                        .cookie(pendingSignupSession())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupBody(true, true, true, false, TERMS_VERSION)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        assertThat(userRepository.existsByKakaoId(kakaoId)).isFalse();
    }

    @Test
    @DisplayName("쿠키와 다른 X-XSRF-TOKEN 값은 403")
    void postWithMismatchedCsrfIs403() throws Exception {
        Cookie xsrf = xsrfCookie();
        mvc.perform(post("/api/signup")
                        .cookie(xsrf, pendingSignupSession())
                        .header(XSRF_HEADER, "wrong-" + xsrf.getValue())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupBody(true, true, true, false, TERMS_VERSION)))
                .andExpect(status().isForbidden());
    }

    // ---- 로그아웃 ----

    @Test
    @DisplayName("로그아웃하면 세션이 끝나고 GET /api/me 가 다시 401이다")
    void logoutEndsSession() throws Exception {
        Cookie pending = pendingSignupSession();
        Cookie loggedIn = sessionCookieAfter(signUpOk(pending, false), pending);

        mvc.perform(get("/api/me").cookie(loggedIn)).andExpect(status().isOk());

        mvc.perform(postWithCsrf("/api/auth/logout", loggedIn))
                .andExpect(status().isNoContent())
                .andExpect(header().exists("Set-Cookie"));

        mvc.perform(get("/api/me").cookie(loggedIn))
                .andExpect(status().isUnauthorized());
    }
}
