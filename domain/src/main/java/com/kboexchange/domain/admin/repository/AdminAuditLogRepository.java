package com.kboexchange.domain.admin.repository;

import com.kboexchange.domain.admin.domain.AdminAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLog, Long> {

    List<AdminAuditLog> findByTargetTypeAndTargetIdOrderByIdAsc(String targetType, Long targetId);
}
