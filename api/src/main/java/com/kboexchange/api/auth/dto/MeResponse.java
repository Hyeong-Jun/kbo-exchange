package com.kboexchange.api.auth.dto;

import com.kboexchange.domain.user.dto.MeView;

import java.time.Instant;

/** GET /api/me 응답. */
public record MeResponse(Long userId,
                         String nickname,
                         String analyticsConsent,
                         boolean isInternal,
                         Instant createdAt) {

    public static MeResponse from(MeView view) {
        return new MeResponse(view.userId(), view.nickname(), view.analyticsConsent().name(),
                view.isInternal(), view.createdAt());
    }
}
