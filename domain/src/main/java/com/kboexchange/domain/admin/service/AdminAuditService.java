package com.kboexchange.domain.admin.service;

import com.kboexchange.domain.admin.domain.AdminAuditLog;
import com.kboexchange.domain.admin.repository.AdminAuditLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

/**
 * 운영자 화면 접속 기록(ADM-01 '상태와 예외' 마지막 줄). 계정, 일시, 접속 IP, 본 화면·기간을 남기고 지우지 않는다.
 */
@Service
public class AdminAuditService {

    private final AdminAuditLogRepository repository;
    private final Clock clock;

    public AdminAuditService(AdminAuditLogRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    /**
     * 화면 접속을 남긴다. detail 은 {"screen":"ADM-01","range":"4w"} 모양.
     *
     * @param screen 화면 ID(영문·숫자·하이픈)
     * @param range  기간 값(4w, 12w, season)
     */
    @Transactional
    public AdminAuditLog recordScreenView(Long adminUserId, String screen, String range, String ip) {
        String detail = "{\"screen\":\"" + screen + "\",\"range\":\"" + range + "\"}";
        return repository.save(new AdminAuditLog(adminUserId, AdminAuditLog.ACTION_ANALYTICS_VIEW,
                AdminAuditLog.TARGET_SCREEN, AdminAuditLog.NO_TARGET_ID, detail, ip, clock.instant()));
    }
}
