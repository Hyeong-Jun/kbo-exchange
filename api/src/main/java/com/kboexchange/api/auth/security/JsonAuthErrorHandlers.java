package com.kboexchange.api.auth.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * API는 로그인 페이지로 보내지 않고 JSON 오류를 준다. 형식은 다른 오류와 같은 { code, message }.
 */
public final class JsonAuthErrorHandlers {

    private JsonAuthErrorHandlers() {
    }

    /** 로그인하지 않은 요청 → 401. */
    public static AuthenticationEntryPoint unauthorized() {
        return (request, response, ex) ->
                write(response, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "로그인이 필요해요.");
    }

    /** 로그인은 했지만 막힌 요청(CSRF 실패 포함) → 403. */
    public static AccessDeniedHandler forbidden() {
        return (request, response, ex) ->
                write(response, HttpStatus.FORBIDDEN, "FORBIDDEN", "요청을 처리할 수 없어요. 새로고침한 뒤 다시 시도해 주세요.");
    }

    private static void write(HttpServletResponse response, HttpStatus status, String code, String message)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }
}
