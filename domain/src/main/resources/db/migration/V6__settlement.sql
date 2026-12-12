-- 5단계: 정산 배치. docs/api/settlement.md '테이블' 표가 기준이다.
-- 모든 실제 테이블은 tb_로 시작한다. 시각은 DATETIME(6) UTC, 날짜(kst_date)는 한국 날짜다.

-- 운영자 역할. 관리자는 DB에서 직접 지정한다(UPDATE tb_users SET role = 'ADMIN' WHERE id = ?).
ALTER TABLE tb_users
    ADD COLUMN role VARCHAR(10) NOT NULL DEFAULT 'USER' COMMENT '역할. USER, ADMIN. 관리자는 DB에서 직접 지정하고, 요청마다 이 값을 읽는다' AFTER is_internal;

-- 경기 종류. 시범경기는 가격·배당에 반영하지 않으므로 수집기가 저장하지 않는다.
-- 시즌 끝(한국시리즈 4승)을 알기 위해 포스트시즌 라운드를 둔다.
ALTER TABLE tb_games
    ADD COLUMN game_type VARCHAR(12) NOT NULL DEFAULT 'REGULAR' COMMENT '경기 종류. REGULAR(정규시즌), POSTSEASON. 시범경기는 저장하지 않는다' AFTER double_header_no,
    ADD COLUMN postseason_round VARCHAR(16) NULL COMMENT '포스트시즌 라운드. WILDCARD, SEMI_PLAYOFF, PLAYOFF, KOREAN_SERIES. 정규시즌은 NULL' AFTER game_type,
    ADD KEY ix_tb_games_season_type (season_year, game_type);

-- 경기 하나의 정산 기록(애그리거트 루트). 경기마다 한 행. 취소 경기는 행이 없다.
CREATE TABLE tb_settlements (
    id                 BIGINT        NOT NULL AUTO_INCREMENT COMMENT '정산 ID',
    game_id            BIGINT        NOT NULL COMMENT '정산한 경기',
    kst_date           DATE          NOT NULL COMMENT '경기일(한국 날짜). 정산한 경기의 game_date',
    price_rule_id      BIGINT        NOT NULL COMMENT '쓴 가격 규칙(tb_price_rules.id). 경기일에 유효한 행',
    winner_team_id     BIGINT        NULL COMMENT '이긴 구단. 무승부면 NULL',
    home_change_pct    DECIMAL(5, 2) NOT NULL COMMENT '홈 구단 변동률(%). 부호 있음',
    away_change_pct    DECIMAL(5, 2) NOT NULL COMMENT '원정 구단 변동률(%). 부호 있음',
    home_price_before  BIGINT        NOT NULL COMMENT '홈 구단 경기 전 기준가(P)',
    home_price_after   BIGINT        NOT NULL COMMENT '홈 구단 새 기준가(P). 1P 미만 반올림',
    away_price_before  BIGINT        NOT NULL COMMENT '원정 구단 경기 전 기준가(P)',
    away_price_after   BIGINT        NOT NULL COMMENT '원정 구단 새 기준가(P). 1P 미만 반올림',
    dividend_per_share BIGINT        NOT NULL COMMENT '이긴 구단 주당 배당(P) = floor(경기 전 기준가 × 배당률). 무승부 0',
    source             VARCHAR(20)   NOT NULL COMMENT 'COLLECTOR(수집 결과로 배치가 정산), ADMIN(운영자 수동 입력)',
    settled_by_user_id BIGINT        NULL COMMENT '수동 정산한 운영자 사용자 ID. 감사 기록이라 FK 를 두지 않는다',
    created_at         DATETIME(6)   NOT NULL COMMENT '정산한 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_settlements_game (game_id),
    KEY ix_tb_settlements_kst_date (kst_date),
    CONSTRAINT fk_tb_settlements_game FOREIGN KEY (game_id) REFERENCES tb_games (id),
    CONSTRAINT fk_tb_settlements_rule FOREIGN KEY (price_rule_id) REFERENCES tb_price_rules (id),
    CONSTRAINT fk_tb_settlements_winner FOREIGN KEY (winner_team_id) REFERENCES tb_teams (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '경기별 정산 기록. 가격 변동과 주당 배당, 누가 어떻게 정산했는지';

-- 멤버별 정산 내역. 정산 시각에 두 구단 중 하나라도 들고 있던 멤버마다, 구단마다 한 행.
-- 배당은 거래 기록이라 탈퇴 다음 날 지운다(사용자·멤버 FK CASCADE, 삭제 배치도 명시적으로 지운다).
CREATE TABLE tb_member_settlements (
    id                  BIGINT      NOT NULL AUTO_INCREMENT COMMENT '멤버 정산 내역 ID',
    settlement_id       BIGINT      NOT NULL COMMENT '정산 ID(tb_settlements.id)',
    league_id           BIGINT      NOT NULL COMMENT '리그 ID',
    league_member_id    BIGINT      NOT NULL COMMENT '리그 멤버 행 ID',
    user_id             BIGINT      NOT NULL COMMENT '사용자 ID. 탈퇴 삭제 배치용',
    team_id             BIGINT      NOT NULL COMMENT '들고 있던 구단',
    qty                 INT         NOT NULL COMMENT '정산 시각의 보유 수량(주)',
    price_before        BIGINT      NOT NULL COMMENT '경기 전 기준가(P)',
    price_after         BIGINT      NOT NULL COMMENT '새 기준가(P)',
    price_change_amount BIGINT      NOT NULL COMMENT '평가액 변화(P) = 수량 × (새 기준가 − 경기 전 기준가)',
    dividend_per_share  BIGINT      NOT NULL COMMENT '주당 배당(P). 진 구단·무승부는 0',
    dividend_amount     BIGINT      NOT NULL COMMENT '받은 배당(P) = 수량 × 주당 배당. 현금에 더했다',
    created_at          DATETIME(6) NOT NULL COMMENT '정산한 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_member_settlements_settlement_member_team (settlement_id, league_member_id, team_id),
    KEY ix_tb_member_settlements_member_created (league_member_id, created_at),
    KEY ix_tb_member_settlements_user_id (user_id),
    CONSTRAINT fk_tb_member_settlements_settlement FOREIGN KEY (settlement_id) REFERENCES tb_settlements (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_member_settlements_league FOREIGN KEY (league_id) REFERENCES tb_leagues (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_member_settlements_member FOREIGN KEY (league_member_id) REFERENCES tb_league_members (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_member_settlements_user FOREIGN KEY (user_id) REFERENCES tb_users (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_member_settlements_team FOREIGN KEY (team_id) REFERENCES tb_teams (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '멤버별 정산 내역. 홈 어제 정산과 시즌 결산(가장 많이 번 구단)의 재료';

-- 운영자 알림. dedup_key 유일 제약이 '같은 알림은 1번만'을 지킨다(경기마다 정산 지연 1번, 시즌마다 개막일 없음 1번).
CREATE TABLE tb_ops_alerts (
    id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '알림 ID',
    alert_type VARCHAR(30)  NOT NULL COMMENT '알림 종류. SETTLEMENT_DELAYED, SEASON_OPENING_MISSING',
    dedup_key  VARCHAR(100) NOT NULL COMMENT '중복 방지 키. 예: SETTLEMENT_DELAYED:123, SEASON_OPENING_MISSING:2027',
    game_id    BIGINT       NULL COMMENT '관련 경기. 경기와 상관없는 알림은 NULL',
    message    VARCHAR(500) NOT NULL COMMENT '보낸(보낼) 문구. 개인정보를 넣지 않는다',
    channel    VARCHAR(10)  NULL COMMENT '보낸 곳. WEBHOOK, LOG(웹훅 주소가 없을 때). 보내기 전 NULL',
    sent_at    DATETIME(6)  NULL COMMENT '보낸 시각(UTC). NULL 이면 아직 못 보냄',
    attempts   INT          NOT NULL DEFAULT 0 COMMENT '보내기 시도 횟수. 최대 3번',
    last_error VARCHAR(300) NULL COMMENT '마지막 실패 이유',
    created_at DATETIME(6)  NOT NULL COMMENT '알림을 만든 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_ops_alerts_dedup_key (dedup_key),
    KEY ix_tb_ops_alerts_sent_at (sent_at),
    CONSTRAINT fk_tb_ops_alerts_game FOREIGN KEY (game_id) REFERENCES tb_games (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '운영자 알림(디스코드·슬랙 웹훅). 정산 지연, 개막일 없음';

-- 운영자 작업 감사 기록. 탈퇴해도 지우지 않는다(ADM-01 운영자 접속 기록과 같은 근거, 1년 이상 보관).
CREATE TABLE tb_admin_audit_logs (
    id            BIGINT        NOT NULL AUTO_INCREMENT COMMENT '감사 기록 ID',
    admin_user_id BIGINT        NOT NULL COMMENT '작업한 운영자 사용자 ID. 감사 기록이라 FK 를 두지 않는다',
    action        VARCHAR(50)   NOT NULL COMMENT '작업. GAME_RESULT_INPUT(경기 결과 수동 입력)',
    target_type   VARCHAR(30)   NOT NULL COMMENT '대상 종류. GAME',
    target_id     BIGINT        NOT NULL COMMENT '대상 ID',
    detail        VARCHAR(1000) NULL COMMENT '바꾸기 전·후(JSON 문자열)',
    ip            VARCHAR(45)   NULL COMMENT '요청 IP',
    created_at    DATETIME(6)   NOT NULL COMMENT '작업 시각(UTC)',
    PRIMARY KEY (id),
    KEY ix_tb_admin_audit_logs_created_at (created_at),
    KEY ix_tb_admin_audit_logs_target (target_type, target_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '운영자 작업 감사 기록. 누가 언제 무엇을 바꿨는지';

-- 시즌. 연도마다 한 행. 정규시즌 개막일(수집기가 시범경기를 가르는 기준)과 1월 1일 초기화 실행 기록을 둔다.
-- 개막일은 운영자가 시즌마다 SQL 로 넣는다(README '로컬 실행'). 초기화 잡은 reset_at 으로 해마다 한 번만 돈다.
CREATE TABLE tb_seasons (
    season_year        INT         NOT NULL COMMENT '시즌 연도',
    opening_date       DATE        NULL COMMENT '정규시즌 개막일(KST). 운영자가 SQL로 넣는다',
    reset_at           DATETIME(6) NULL COMMENT '1월 1일 시즌 초기화를 한 시각(UTC). NULL 이면 아직',
    reset_member_count INT         NULL COMMENT '초기화 때 자금을 처음으로 돌린 멤버 수',
    created_at         DATETIME(6) NOT NULL COMMENT '행을 만든 시각(UTC)',
    updated_at         DATETIME(6) NOT NULL COMMENT '마지막으로 바꾼 시각(UTC)',
    PRIMARY KEY (season_year)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '시즌. 정규시즌 개막일과 시즌 초기화 기록. 연도마다 한 행';

-- 2026 시즌 개막가는 V4 가 넣었으므로 2026 초기화는 이미 한 것으로 둔다. 개막일은 운영자가 넣는다.
INSERT INTO tb_seasons (season_year, opening_date, reset_at, reset_member_count, created_at, updated_at)
VALUES (2026, NULL, UTC_TIMESTAMP(6), 0, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6));
