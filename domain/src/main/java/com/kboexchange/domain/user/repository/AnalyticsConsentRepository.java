package com.kboexchange.domain.user.repository;

import com.kboexchange.domain.user.domain.AnalyticsConsent;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AnalyticsConsentRepository extends JpaRepository<AnalyticsConsent, Long> {
}
