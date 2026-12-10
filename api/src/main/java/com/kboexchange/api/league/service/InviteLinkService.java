package com.kboexchange.api.league.service;

import com.kboexchange.api.global.config.AppProperties;
import com.kboexchange.api.league.dto.InviteCreatedResponse;
import com.kboexchange.domain.league.dto.InviteCreated;
import org.springframework.stereotype.Service;

/** 초대 코드를 프런트 링크 `{APP_BASE_URL}/invite/{code}` 로 만든다. 링크 모양은 프런트 경로와 맞춘다. */
@Service
public class InviteLinkService {

    public static final String INVITE_PATH = "/invite/";

    private final AppProperties appProperties;

    public InviteLinkService(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    public String urlFor(String code) {
        return appProperties.url(INVITE_PATH + code);
    }

    public InviteCreatedResponse toResponse(InviteCreated created) {
        return new InviteCreatedResponse(created.inviteId(), created.inviteCode(), urlFor(created.inviteCode()));
    }
}
