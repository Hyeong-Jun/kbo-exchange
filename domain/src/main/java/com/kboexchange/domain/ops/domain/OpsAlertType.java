package com.kboexchange.domain.ops.domain;

/** 운영자 알림 종류(tb_ops_alerts.alert_type). 같은 알림은 dedup_key 로 1번만 보낸다. */
public enum OpsAlertType {
    /** 경기가 끝나고 30분이 지나도 정산이 안 됨(docs/screens.md MKT-02 정산 규칙). 경기마다 1번만. */
    SETTLEMENT_DELAYED,
    /** 출처가 어떤 시즌 경기를 줬는데 그 시즌의 정규시즌 개막일(tb_seasons.opening_date)이 없음. 시즌마다 1번만. */
    SEASON_OPENING_MISSING
}
