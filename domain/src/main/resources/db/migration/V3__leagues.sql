-- 3단계: 리그. docs/api/league.md '테이블' 표가 기준이다.
-- 모든 실제 테이블은 tb_로 시작한다. 시각은 DATETIME(6) UTC.

-- 리그(논리 이름 leagues). 친구끼리 2~20명. 만든 사람이 리그장(OWNER).
CREATE TABLE tb_leagues (
    id            BIGINT      NOT NULL AUTO_INCREMENT COMMENT '리그 ID',
    name          VARCHAR(20) NOT NULL COMMENT '리그 이름(앞뒤 공백 제거, 2~20자)',
    owner_user_id BIGINT      NOT NULL COMMENT '리그장 사용자 ID. 탈퇴하면 가장 오래된 멤버에게 넘긴다(MY-01 ④)',
    max_members   INT         NOT NULL DEFAULT 20 COMMENT '정원. 만들 때의 설정값을 복사해 둔다. 이 수에 닿으면 참여를 거절',
    created_at    DATETIME(6) NOT NULL COMMENT '만든 시각(UTC)',
    PRIMARY KEY (id),
    CONSTRAINT fk_tb_leagues_owner FOREIGN KEY (owner_user_id) REFERENCES tb_users (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '리그. 친구끼리 2~20명';

-- 초대. 멤버가 '친구 초대'를 누를 때마다 한 행이 생긴다. 행 수가 공유 횟수다(분석 invite_share와 잇는다).
-- 코드는 만료되지 않는다. 리그가 지워지면 함께 지워진다.
CREATE TABLE tb_league_invites (
    id              BIGINT      NOT NULL AUTO_INCREMENT COMMENT '초대 ID. league_members.invite_id가 가리킨다',
    league_id       BIGINT      NOT NULL COMMENT '리그 ID',
    inviter_user_id BIGINT      NOT NULL COMMENT '초대한 사용자 ID',
    code            VARCHAR(8)  NOT NULL COMMENT '초대 코드. 대문자·숫자 8자(0 O 1 I 제외), 암호학적 난수',
    created_at      DATETIME(6) NOT NULL COMMENT '만든 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_league_invites_code (code),
    KEY ix_tb_league_invites_league_id (league_id),
    CONSTRAINT fk_tb_league_invites_league FOREIGN KEY (league_id) REFERENCES tb_leagues (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_league_invites_inviter FOREIGN KEY (inviter_user_id) REFERENCES tb_users (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '리그 초대 코드. 공유 버튼 한 번이 한 행';

-- 리그 멤버(논리 이름 league_members). 자금은 리그마다 따로다.
CREATE TABLE tb_league_members (
    id           BIGINT      NOT NULL AUTO_INCREMENT COMMENT '멤버 행 ID',
    league_id    BIGINT      NOT NULL COMMENT '리그 ID',
    user_id      BIGINT      NOT NULL COMMENT '사용자 ID',
    role         VARCHAR(10) NOT NULL COMMENT 'OWNER(리그장) 또는 MEMBER',
    invite_id    BIGINT      NULL COMMENT '들어올 때 쓴 초대 ID. 리그장은 NULL. 분석에서 초대 효과를 본다',
    initial_cash BIGINT      NOT NULL COMMENT '들어올 때 받은 자금(P). 그날 유효한 tb_price_rules.initial_cash. 수익률 분모',
    cash         BIGINT      NOT NULL COMMENT '현재 현금(P). 4단계 주문이 바꾼다',
    joined_at    DATETIME(6) NOT NULL COMMENT '들어온 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_league_members_league_user (league_id, user_id),
    KEY ix_tb_league_members_user_id (user_id),
    CONSTRAINT fk_tb_league_members_league FOREIGN KEY (league_id) REFERENCES tb_leagues (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_league_members_user FOREIGN KEY (user_id) REFERENCES tb_users (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_league_members_invite FOREIGN KEY (invite_id) REFERENCES tb_league_invites (id) ON DELETE SET NULL
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '리그 멤버와 리그별 현금';

-- 마지막으로 본 리그(HOME-01 ①). 리그가 지워지면 비운다.
ALTER TABLE tb_users
    ADD COLUMN last_league_id BIGINT NULL COMMENT '마지막으로 본 리그 ID. 홈이 이 리그 기준으로 열린다' AFTER invited_by,
    ADD CONSTRAINT fk_tb_users_last_league FOREIGN KEY (last_league_id) REFERENCES tb_leagues (id) ON DELETE SET NULL;
