package com.kboexchange.domain.user.service;

import com.kboexchange.domain.global.FlywayCleanMigrateConfig;
import com.kboexchange.domain.global.KoreaTime;
import com.kboexchange.domain.user.domain.LoginLog;
import com.kboexchange.domain.user.repository.LoginLogRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;

/** 로그인 기록은 3개월(한국 시간 기준) 보관하고 그보다 오래된 것만 지운다. */
@SpringBootTest
@Import(FlywayCleanMigrateConfig.class)
@Transactional
class LoginLogServiceTest {

    @Autowired
    private LoginLogService loginLogService;
    @Autowired
    private LoginLogRepository loginLogRepository;

    @Test
    @DisplayName("로그인 기록은 사용자 ID, 시각, IP를 남긴다")
    void recordStoresUserTimeAndIp() {
        LoginLog saved = loginLogService.record(9_000_001L, "203.0.113.7");

        assertThat(saved.getId()).isNotNull();
        LoginLog found = loginLogRepository.findById(saved.getId()).orElseThrow();
        assertThat(found.getUserId()).isEqualTo(9_000_001L);
        assertThat(found.getIp()).isEqualTo("203.0.113.7");
        assertThat(found.getLoggedInAt()).isNotNull();
    }

    @Test
    @DisplayName("기준 시각에서 3개월이 지난 기록은 지우고, 3개월 안쪽 기록은 남긴다")
    void purgeDeletesOnlyRecordsOlderThanThreeMonths() {
        // 기준: 2026-07-15 12:00 KST. 3개월 전 = 2026-04-15 12:00 KST.
        Instant now = LocalDate.of(2026, 7, 15).atTime(LocalTime.NOON).atZone(KoreaTime.KST).toInstant();
        Instant cutoff = KoreaTime.minusMonths(now, 3);

        LoginLog oneDayBeforeCutoff = loginLogRepository.save(
                new LoginLog(9_000_002L, cutoff.minus(Duration.ofDays(1)), "198.51.100.1"));
        LoginLog oneSecondBeforeCutoff = loginLogRepository.save(
                new LoginLog(9_000_002L, cutoff.minusSeconds(1), "198.51.100.2"));
        LoginLog atCutoff = loginLogRepository.save(
                new LoginLog(9_000_002L, cutoff, "198.51.100.3"));
        LoginLog oneDayAfterCutoff = loginLogRepository.save(
                new LoginLog(9_000_002L, cutoff.plus(Duration.ofDays(1)), "198.51.100.4"));

        int deleted = loginLogService.purgeExpired(now);

        assertThat(deleted).isGreaterThanOrEqualTo(2);
        assertThat(loginLogRepository.findById(oneDayBeforeCutoff.getId())).isEmpty();
        assertThat(loginLogRepository.findById(oneSecondBeforeCutoff.getId())).isEmpty();
        assertThat(loginLogRepository.findById(atCutoff.getId())).isPresent();
        assertThat(loginLogRepository.findById(oneDayAfterCutoff.getId())).isPresent();
    }
}
