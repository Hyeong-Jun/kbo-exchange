package com.kboexchange.api.load;

import com.kboexchange.ApiApplication;
import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.auth.security.SessionAuthenticator;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 수집 API 부하 측정(k6)용 서버. 운영 jar 에 들어가지 않도록 api 테스트 소스에 두고 테스트 클래스패스로만 띄운다.
 * 운영 코드에는 테스트용 로그인 엔드포인트가 없다. 로그인 세션은 이 프로세스 안에서 세션 저장소에 직접 만든다.
 *
 * <p>실행: {@code .\gradlew.bat :api:loadTestServer --args="--users=100"} → 다른 창에서 {@code k6 run load/k6/ingest.js}
 * <ul>
 *   <li>test 프로필(kbo_exchange_test, 카카오 더미 값)로 실제 api 서버를 8080 에 띄운다</li>
 *   <li>내부 계정(is_internal)이고 사용 통계 ON 인 가짜 사용자 N명과 세션을 만들고, 세션 쿠키 값을
 *       load/k6/sessions.json(.gitignore)에 쓴다</li>
 *   <li>측정 동안 사용자당 1분 요청 한도를 푼다(한도 자체는 AnalyticsFlowTest 가 확인한다)</li>
 *   <li>Ctrl+C 또는 sessions.json.stop 파일이 생기면 끝난다. 끝날 때 만든 사용자·세션·분석 행을 지운다</li>
 * </ul>
 */
public final class LoadTestServerMain {

    private LoadTestServerMain() {
    }

    public static void main(String[] args) throws Exception {
        int users = intArg(args, "--users=", 100);
        Path out = Path.of(stringArg(args, "--out=", "../load/k6/sessions.json")).toAbsolutePath().normalize();
        Path stop = Path.of(out + ".stop");
        Files.deleteIfExists(stop);

        // 명령줄 인자로 넘겨야 application.yml·application-test.yml 값보다 앞선다(builder.properties 는 가장 뒤로 밀린다).
        List<String> springArgs = new ArrayList<>(List.of(
                "--app.analytics.auto-flush=true",
                "--app.analytics.ingest-requests-per-minute=1000000",
                "--logging.level.root=WARN",
                "--logging.level.com.kboexchange=INFO"));
        springArgs.addAll(List.of(args));
        ConfigurableApplicationContext context = new SpringApplicationBuilder(ApiApplication.class)
                .profiles("test")
                .run(springArgs.toArray(String[]::new));

        JdbcClient jdbc = context.getBean(JdbcClient.class);
        @SuppressWarnings("unchecked")
        SessionRepository<Session> sessions = (SessionRepository<Session>) context.getBean(SessionRepository.class);
        List<Long> userIds = new ArrayList<>();
        List<String> sessionIds = new ArrayList<>();
        context.addApplicationListener((ContextClosedEvent e) -> cleanUp(jdbc, sessions, userIds, sessionIds));

        List<String> cookies = new ArrayList<>();
        for (int i = 0; i < users; i++) {
            long userId = createUser(jdbc);
            userIds.add(userId);
            Session session = sessions.createSession();
            session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                    new SecurityContextImpl(UsernamePasswordAuthenticationToken.authenticated(
                            new AuthenticatedUser(userId), null,
                            List.of(new SimpleGrantedAuthority(SessionAuthenticator.ROLE_USER)))));
            sessions.save(session);
            sessionIds.add(session.getId());
            cookies.add(Base64.getEncoder().encodeToString(session.getId().getBytes(StandardCharsets.UTF_8)));
        }
        Files.createDirectories(out.getParent());
        Files.writeString(out, "[\n  \"" + String.join("\",\n  \"", cookies) + "\"\n]\n", StandardCharsets.UTF_8);
        System.out.printf("부하 측정 서버 준비: 사용자 %d명, 세션 파일 %s%n끝내려면 Ctrl+C 또는 %s 파일을 만든다%n",
                users, out, stop);

        while (context.isActive() && !Files.exists(stop)) {
            Thread.sleep(1000);
        }
        Files.deleteIfExists(stop);
        context.close();
    }

    /** 가입 때 닉네임을 받으므로(docs/api/auth.md '닉네임 규칙') 규칙에 맞는 가짜 닉네임을 넣는다. 중복은 허용된다. */
    private static long createUser(JdbcClient jdbc) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO tb_users (kakao_id, nickname, is_internal, created_at) "
                        + "VALUES (:k, '부하측정', TRUE, UTC_TIMESTAMP(6))")
                .param("k", "load-" + UUID.randomUUID())
                .update(key);
        long id = Objects.requireNonNull(key.getKey()).longValue();
        jdbc.sql("INSERT INTO tb_analytics_consent (user_id, state, changed_at) VALUES (:id, 'ON', UTC_TIMESTAMP(6))")
                .param("id", id).update();
        return id;
    }

    /** 만든 것을 지운다. 분석 행은 user_id 에 FK 가 없어 직접 지운다. */
    private static void cleanUp(JdbcClient jdbc, SessionRepository<Session> sessions, List<Long> userIds,
                                List<String> sessionIds) {
        sessionIds.forEach(sessions::deleteById);
        long raw = 0;
        for (Long id : userIds) {
            raw += jdbc.sql("DELETE FROM tb_event_raw WHERE user_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_user_identity WHERE user_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM tb_users WHERE id = :id").param("id", id).update();
        }
        System.out.printf("정리: 사용자 %d명, 원본 이벤트 %d행 삭제%n", userIds.size(), raw);
    }

    private static int intArg(String[] args, String prefix, int fallback) {
        String v = stringArg(args, prefix, null);
        return v == null ? fallback : Integer.parseInt(v);
    }

    private static String stringArg(String[] args, String prefix, String fallback) {
        for (String a : args) {
            if (a.startsWith(prefix)) {
                return a.substring(prefix.length());
            }
        }
        return fallback;
    }
}
