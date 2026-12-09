-- 가격 규칙 설정 테이블(논리 이름 price_rules, 실제 이름 tb_price_rules).
-- docs/screens.md MKT-02 '가격 규칙'과 CLAUDE.md '도메인 규칙'의 수치를 코드가 아니라 여기서 읽는다.
-- 규칙 한 벌이 한 행이다. 수치를 바꿀 때는 행을 고치지 않고 새 행을 넣는다.
-- 정산은 경기일(한국 날짜)에 유효한 행(effective_from <= 경기일 중 가장 최근)을 쓴다.
-- 그래서 시범경기 기간에 수치를 바꿔도 과거 정산을 그대로 설명할 수 있다.
CREATE TABLE tb_price_rules (
    id                    BIGINT        NOT NULL AUTO_INCREMENT COMMENT '규칙 ID',
    effective_from        DATE          NOT NULL COMMENT '적용 시작일(한국 날짜). 이 날짜의 경기부터 적용',
    win_change_pct        DECIMAL(5, 2) NOT NULL COMMENT '승리 시 기준가 변동률(%). 패배는 같은 크기로 하락',
    margin_threshold_runs INT           NOT NULL COMMENT '추가 변동이 시작되는 점수 차',
    margin_step_pct       DECIMAL(5, 2) NOT NULL COMMENT '점수 차 1점당 추가 변동률(%p)',
    max_change_pct        DECIMAL(5, 2) NOT NULL COMMENT '한 경기 최대 변동률(%)',
    dividend_pct          DECIMAL(5, 2) NOT NULL COMMENT '이긴 구단 보유자가 받는 주당 배당률(기준가 대비 %). 1P 미만 버림',
    initial_cash          BIGINT        NOT NULL COMMENT '리그 참여 시 지급하는 시작 자금(P)',
    note                  VARCHAR(200)  NULL COMMENT '이 규칙을 넣은 이유',
    created_at            DATETIME(6)   NOT NULL COMMENT '행을 넣은 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_price_rules_effective_from (effective_from)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '가격·배당·시작 자금 규칙. 규칙 한 벌이 한 행';

-- 초안 값. docs/screens.md MKT-02 가격 규칙(승리 +2%, 2점 차부터 1점당 +0.3%p, 최대 +4%, 배당 0.5%)과
-- 핵심 규칙(시작 자금 1,000,000P). 시범경기 기간에 조정한다.
INSERT INTO tb_price_rules
    (effective_from, win_change_pct, margin_threshold_runs, margin_step_pct, max_change_pct, dividend_pct, initial_cash, note, created_at)
VALUES
    ('2026-01-01', 2.00, 2, 0.30, 4.00, 0.50, 1000000, '초안(docs/screens.md MKT-02)', UTC_TIMESTAMP(6));
