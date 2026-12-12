package com.kboexchange.domain.user.service;

import com.kboexchange.domain.user.domain.AnalyticsConsent;
import com.kboexchange.domain.user.domain.ConsentState;
import com.kboexchange.domain.user.domain.UserNotFoundException;
import com.kboexchange.domain.user.repository.AnalyticsConsentRepository;
import com.kboexchange.domain.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

/**
 * 사용 통계 동의 조회·변경(USR-03, docs/api/analytics.md '사용 통계 동의 API').
 * 동의는 가입 트랜잭션에 들어가는 업무 데이터라 domain 에 둔다. analytics 모듈은 읽기만 한다.
 * 끄면 그 순간부터 기록이 멈추고(수집·@TrackUsage 가 요청마다 이 값을 읽는다), 다음 날 철회 삭제 작업이 지운다.
 */
@Service
public class AnalyticsConsentService {

    private final AnalyticsConsentRepository consentRepository;
    private final UserRepository userRepository;
    private final Clock clock;

    public AnalyticsConsentService(AnalyticsConsentRepository consentRepository,
                                   UserRepository userRepository,
                                   Clock clock) {
        this.consentRepository = consentRepository;
        this.userRepository = userRepository;
        this.clock = clock;
    }

    /** 지금 동의 행. 가입 전 만든 계정처럼 행이 없으면 비어 있고, 화면은 OFF 로 본다. */
    @Transactional(readOnly = true)
    public Optional<AnalyticsConsent> find(Long userId) {
        return consentRepository.findById(userId);
    }

    /** 상태를 바꾼다. 같은 값이면 그대로 둔다(changedAt 유지). 행이 없으면 만든다. */
    @Transactional
    public AnalyticsConsent change(Long userId, ConsentState state) {
        if (!userRepository.existsById(userId)) {
            throw new UserNotFoundException(userId);
        }
        Optional<AnalyticsConsent> existing = consentRepository.findById(userId);
        if (existing.isEmpty()) {
            return consentRepository.save(new AnalyticsConsent(userId, state, now()));
        }
        AnalyticsConsent consent = existing.get();
        consent.change(state, now());
        return consent;
    }

    /** DATETIME(6) 에 저장되는 정밀도(마이크로초)로 자른다. 응답 값과 다시 읽은 값이 같아야 한다. */
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
