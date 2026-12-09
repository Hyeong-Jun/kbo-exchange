package com.kboexchange.domain.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * 로그인 기록(접속 일시, IP). 테이블 tb_login_logs(논리 이름 login_log).
 * 통신비밀보호법 제15조의2에 따라 3개월 보관하고, 탈퇴해도 남으므로 사용자에 FK가 없다.
 * 사용 통계 동의와 상관없이 남긴다. 수사기관의 적법한 요청 말고는 쓰지 않는다.
 */
@Entity
@Table(name = "tb_login_logs")
public class LoginLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "logged_in_at", nullable = false)
    private Instant loggedInAt;

    @Column(name = "ip", nullable = false, length = 45)
    private String ip;

    /** JPA 전용. */
    protected LoginLog() {
    }

    public LoginLog(Long userId, Instant loggedInAt, String ip) {
        this.userId = Objects.requireNonNull(userId, "userId");
        this.loggedInAt = Objects.requireNonNull(loggedInAt, "loggedInAt");
        this.ip = Objects.requireNonNull(ip, "ip");
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public Instant getLoggedInAt() {
        return loggedInAt;
    }

    public String getIp() {
        return ip;
    }
}
