-- 4단계: 구단, 경기, 기준가, 보유, 주문. docs/api/market.md '테이블' 표가 기준이다.
-- 모든 실제 테이블은 tb_로 시작한다. 시각은 DATETIME(6) UTC, 날짜(game_date, price_date)는 한국 날짜다.

-- 구단(논리 이름 teams). KBO 10개. 공개된 구단명만 두고 로고 같은 자산은 넣지 않는다.
CREATE TABLE tb_teams (
    id         BIGINT      NOT NULL COMMENT '구단 ID. seed 로 고정(1~10)',
    code       VARCHAR(3)  NOT NULL COMMENT '구단 코드(LG, OB, SSG, KT, SS, NC, LT, HH, KIA, WO)',
    name       VARCHAR(20) NOT NULL COMMENT '구단 이름',
    short_name VARCHAR(10) NOT NULL COMMENT '화면에 짧게 쓰는 이름',
    sort_order INT         NOT NULL COMMENT '기본 정렬 순서',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_teams_code (code)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = 'KBO 구단 10개';

INSERT INTO tb_teams (id, code, name, short_name, sort_order) VALUES
    (1, 'LG',  'LG 트윈스',   'LG',   1),
    (2, 'OB',  '두산 베어스', '두산', 2),
    (3, 'SSG', 'SSG 랜더스',  'SSG',  3),
    (4, 'KT',  'kt wiz',      'KT',   4),
    (5, 'SS',  '삼성 라이온즈', '삼성', 5),
    (6, 'NC',  'NC 다이노스', 'NC',   6),
    (7, 'LT',  '롯데 자이언츠', '롯데', 7),
    (8, 'HH',  '한화 이글스', '한화', 8),
    (9, 'KIA', 'KIA 타이거즈', 'KIA', 9),
    (10, 'WO', '키움 히어로즈', '키움', 10);

-- 경기(논리 이름 games). 일정·결과 출처는 아직 정하지 않아 컬럼만 둔다. 채우는 것은 5단계(수집 어댑터 또는 관리자 입력).
CREATE TABLE tb_games (
    id               BIGINT      NOT NULL AUTO_INCREMENT COMMENT '경기 ID',
    season_year      INT         NOT NULL COMMENT '시즌 연도. 시즌 구분이 정해지면 테이블로 뺄 수 있다',
    game_date        DATE        NOT NULL COMMENT '경기일(한국 날짜). 서스펜디드 재개 시 재개일로 갱신',
    starts_at        DATETIME(6) NOT NULL COMMENT '경기 시작 시각(UTC). 이 시각부터 거래 마감',
    home_team_id     BIGINT      NOT NULL COMMENT '홈 구단 ID',
    away_team_id     BIGINT      NOT NULL COMMENT '원정 구단 ID',
    double_header_no TINYINT     NOT NULL DEFAULT 0 COMMENT '더블헤더 순번. 단일 경기 0, 더블헤더 1·2',
    status           VARCHAR(12) NOT NULL COMMENT 'SCHEDULED, IN_PROGRESS, FINAL, CANCELED, SUSPENDED',
    home_score       INT         NULL COMMENT '홈 득점. 종료 전 NULL',
    away_score       INT         NULL COMMENT '원정 득점. 종료 전 NULL',
    final_at         DATETIME(6) NULL COMMENT '종료 확정 시각(UTC). 정산 지연 30분을 여기서 잰다',
    settled_at       DATETIME(6) NULL COMMENT '정산 완료 시각(UTC). NULL 이면 미정산',
    source           VARCHAR(20) NULL COMMENT '결과 출처(수집기 이름 또는 ADMIN)',
    source_game_id   VARCHAR(50) NULL COMMENT '출처 쪽 경기 ID',
    created_at       DATETIME(6) NOT NULL COMMENT '행을 넣은 시각(UTC)',
    updated_at       DATETIME(6) NOT NULL COMMENT '마지막으로 바뀐 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_games_source (source, source_game_id),
    KEY ix_tb_games_game_date (game_date),
    KEY ix_tb_games_home_date (home_team_id, game_date),
    KEY ix_tb_games_away_date (away_team_id, game_date),
    KEY ix_tb_games_status (status),
    CONSTRAINT fk_tb_games_home FOREIGN KEY (home_team_id) REFERENCES tb_teams (id),
    CONSTRAINT fk_tb_games_away FOREIGN KEY (away_team_id) REFERENCES tb_teams (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '경기 일정과 결과. 정산 여부(settled_at)도 여기';

-- 기준가(논리 이름 team_prices). 정산 배치가 경기마다 한 행을 넣는다. 그 구단의 가장 최근 행이 지금 기준가다.
-- 개막가는 game_id NULL 행. 유일 제약 (team_id, game_id)은 NULL 을 거르지 않으므로 개막가 중복은 애플리케이션이 막는다.
CREATE TABLE tb_team_prices (
    id          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '기준가 행 ID. 큰 쪽이 더 최근',
    team_id     BIGINT        NOT NULL COMMENT '구단 ID',
    season_year INT           NOT NULL COMMENT '시즌 연도',
    price_date  DATE          NOT NULL COMMENT '경기일(한국 날짜). 개막가는 시즌 시작일',
    game_id     BIGINT        NULL COMMENT '이 가격을 만든 경기. 개막가는 NULL',
    price       BIGINT        NOT NULL COMMENT '기준가(P). 정수',
    change_pct  DECIMAL(6, 2) NOT NULL COMMENT '직전 행 대비 변동률(%). 개막가는 0',
    created_at  DATETIME(6)   NOT NULL COMMENT '행을 넣은 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_team_prices_team_game (team_id, game_id),
    KEY ix_tb_team_prices_team_created (team_id, created_at),
    KEY ix_tb_team_prices_team_date (team_id, price_date),
    CONSTRAINT fk_tb_team_prices_team FOREIGN KEY (team_id) REFERENCES tb_teams (id),
    CONSTRAINT fk_tb_team_prices_game FOREIGN KEY (game_id) REFERENCES tb_games (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '구단 기준가 이력. 가장 최근 행이 지금 기준가';

-- 개막가 10,000P(docs/screens.md 핵심 규칙 '개막 기준가는 모두 10,000P').
-- 시즌 시작 작업은 5단계 몫이지만, 가격 행이 하나도 없으면 시세 화면이 열리지 않아 2026 시즌 개막가를 미리 넣는다.
-- price_date 는 가격 규칙 초안의 적용 시작일과 같은 2026-01-01 로 둔다(실제 개막일은 시즌 구분이 정해지면 5단계에서 다룬다).
INSERT INTO tb_team_prices (team_id, season_year, price_date, game_id, price, change_pct, created_at)
SELECT id, 2026, '2026-01-01', NULL, 10000, 0.00, UTC_TIMESTAMP(6) FROM tb_teams ORDER BY id;

-- 보유(논리 이름 holdings). 리그 멤버마다 구단별 한 행. 수량이 0이 되면 행을 지운다.
CREATE TABLE tb_holdings (
    id               BIGINT      NOT NULL AUTO_INCREMENT COMMENT '보유 행 ID',
    league_member_id BIGINT      NOT NULL COMMENT '리그 멤버 행 ID(tb_league_members.id)',
    team_id          BIGINT      NOT NULL COMMENT '구단 ID',
    qty              INT         NOT NULL COMMENT '보유 수량(주). 0이면 행을 지운다',
    avg_buy_price    BIGINT      NOT NULL COMMENT '평균 매수가(P). 정수로 내림',
    updated_at       DATETIME(6) NOT NULL COMMENT '마지막으로 바뀐 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_holdings_member_team (league_member_id, team_id),
    CONSTRAINT fk_tb_holdings_member FOREIGN KEY (league_member_id) REFERENCES tb_league_members (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_holdings_team FOREIGN KEY (team_id) REFERENCES tb_teams (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '리그 멤버의 구단 보유';

-- 주문(논리 이름 orders). 체결과 거절을 모두 남긴다(분석의 퍼널·거절률). 탈퇴로 사용자가 지워지면 함께 지워진다.
CREATE TABLE tb_orders (
    id               BIGINT      NOT NULL AUTO_INCREMENT COMMENT '주문 ID',
    client_order_id  CHAR(36)    NOT NULL COMMENT '시트를 열 때 만든 UUID. 같은 값은 두 번째도 첫 결과를 돌려준다',
    league_id        BIGINT      NOT NULL COMMENT '리그 ID',
    user_id          BIGINT      NOT NULL COMMENT '사용자 ID',
    league_member_id BIGINT      NOT NULL COMMENT '리그 멤버 행 ID',
    team_id          BIGINT      NOT NULL COMMENT '구단 ID',
    side             VARCHAR(4)  NOT NULL COMMENT 'BUY 또는 SELL',
    qty              INT         NOT NULL COMMENT '요청 수량(주)',
    price            BIGINT      NOT NULL COMMENT '요청 시점 기준가(P)',
    amount           BIGINT      NOT NULL COMMENT '주문 금액(P) = qty × price',
    status           VARCHAR(8)  NOT NULL COMMENT 'FILLED 또는 REJECTED',
    reject_reason    VARCHAR(20) NULL COMMENT '거절 이유. TRADING_CLOSED, INSUFFICIENT_CASH, INSUFFICIENT_QTY, PRICE_CHANGED, INVALID_QTY',
    cash_after       BIGINT      NULL COMMENT '체결 뒤 현금(P). 거절이면 NULL',
    qty_after        INT         NULL COMMENT '체결 뒤 그 구단 보유 수량. 거절이면 NULL',
    created_at       DATETIME(6) NOT NULL COMMENT '주문 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_orders_client_order_id (client_order_id),
    KEY ix_tb_orders_member_created (league_member_id, created_at),
    KEY ix_tb_orders_user_created (user_id, created_at),
    CONSTRAINT fk_tb_orders_league FOREIGN KEY (league_id) REFERENCES tb_leagues (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_orders_user FOREIGN KEY (user_id) REFERENCES tb_users (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_orders_member FOREIGN KEY (league_member_id) REFERENCES tb_league_members (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_orders_team FOREIGN KEY (team_id) REFERENCES tb_teams (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '주문. 체결과 거절 모두 저장';
