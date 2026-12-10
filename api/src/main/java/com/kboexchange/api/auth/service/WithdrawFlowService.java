package com.kboexchange.api.auth.service;

import com.kboexchange.api.auth.security.AuthenticatedUser;
import com.kboexchange.api.auth.security.SessionAuthenticator;
import com.kboexchange.domain.user.service.WithdrawService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.Map;

/**
 * 탈퇴 흐름(docs/api/home.md '탈퇴 처리 · 즉시'). DB 처리는 domain 의 {@link WithdrawService}가 트랜잭션 하나로 하고,
 * 여기서는 그 뒤 이 사람의 세션을 모두 끝낸다. 세션 저장소는 api 모듈만 안다.
 *
 * <p>순서: DB 탈퇴 → 지금 요청의 세션 무효화(쿠키 만료) → 다른 기기의 세션 삭제.
 * 지금 세션을 먼저 무효화해야 응답에 SESSION 쿠키 삭제가 실린다.
 */
@Service
public class WithdrawFlowService {

    private static final Logger log = LoggerFactory.getLogger(WithdrawFlowService.class);

    private final WithdrawService withdrawService;
    private final SessionAuthenticator sessionAuthenticator;
    private final FindByIndexNameSessionRepository<? extends Session> sessionRepository;
    private final Clock clock;

    public WithdrawFlowService(WithdrawService withdrawService,
                               SessionAuthenticator sessionAuthenticator,
                               FindByIndexNameSessionRepository<? extends Session> sessionRepository,
                               Clock clock) {
        this.withdrawService = withdrawService;
        this.sessionAuthenticator = sessionAuthenticator;
        this.sessionRepository = sessionRepository;
        this.clock = clock;
    }

    /** 이미 탈퇴한 사람이 다시 눌러도 세션만 끝내고 조용히 끝난다(204). */
    public void withdraw(Long userId, HttpServletRequest request) {
        boolean changed = withdrawService.withdraw(userId, clock.instant());
        sessionAuthenticator.logout(request);
        int others = deleteAllSessionsOf(userId);
        log.info("탈퇴: userId={}, 처음={}, 지운 다른 세션={}개", userId, changed, others);
    }

    private int deleteAllSessionsOf(Long userId) {
        Map<String, ? extends Session> sessions =
                sessionRepository.findByPrincipalName(AuthenticatedUser.principalNameOf(userId));
        sessions.keySet().forEach(sessionRepository::deleteById);
        return sessions.size();
    }
}
