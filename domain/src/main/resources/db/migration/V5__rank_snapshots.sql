-- 6단계: 일간 수익률·순위 스냅샷. docs/api/home.md '테이블' 표가 기준이다.
-- 분석 설계(docs/analytics-design.md)가 거래소 테이블에 요구하는 '일간 수익률·순위 스냅샷'.
-- 6단계는 테이블만 만들고 읽기만 한다. 행은 5단계 정산 배치가 정산 뒤 리그마다 넣는다.
-- 탈퇴로 사용자나 리그가 지워지면 함께 지워진다.
CREATE TABLE tb_rank_snapshots (
    id               BIGINT        NOT NULL AUTO_INCREMENT COMMENT '스냅샷 행 ID',
    league_id        BIGINT        NOT NULL COMMENT '리그 ID',
    user_id          BIGINT        NOT NULL COMMENT '사용자 ID',
    league_member_id BIGINT        NOT NULL COMMENT '리그 멤버 행 ID(tb_league_members.id)',
    kst_date         DATE          NOT NULL COMMENT '정산 기준일(한국 날짜)',
    total_assets     BIGINT        NOT NULL COMMENT '그날 정산 뒤 총자산(P) = 현금 + Σ(보유 수량 × 기준가)',
    return_pct       DECIMAL(8, 2) NOT NULL COMMENT '시즌 수익률(%) = (총자산 ÷ 시작 자금 − 1) × 100, 소수 둘째 자리',
    rank_no          INT           NOT NULL COMMENT '리그 안 순위(1부터). 동률은 먼저 들어온 사람이 위',
    created_at       DATETIME(6)   NOT NULL COMMENT '행을 넣은 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_rank_snapshots_league_user_date (league_id, user_id, kst_date),
    KEY ix_tb_rank_snapshots_league_date (league_id, kst_date),
    KEY ix_tb_rank_snapshots_user_id (user_id),
    CONSTRAINT fk_tb_rank_snapshots_league FOREIGN KEY (league_id) REFERENCES tb_leagues (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_rank_snapshots_user FOREIGN KEY (user_id) REFERENCES tb_users (id) ON DELETE CASCADE,
    CONSTRAINT fk_tb_rank_snapshots_member FOREIGN KEY (league_member_id) REFERENCES tb_league_members (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '리그별 일간 수익률·순위 스냅샷. 정산 배치가 쓰고 순위 화면이 읽는다';
