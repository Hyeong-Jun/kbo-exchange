-- 7단계: 사용자 행동 분석(docs/api/analytics.md '테이블', docs/analytics-design.md '테이블').
-- 분석 테이블은 user_id 에 FK 를 두지 않는다. 지우는 일은 탈퇴·철회 삭제 배치가 한다(업무 테이블 삭제와 묶이지 않게).
-- 시각은 UTC DATETIME(3), 날짜는 한국 날짜다.

CREATE TABLE tb_event_raw (
    event_id    CHAR(36)    NOT NULL COMMENT '이벤트 ID(UUID v7 문자열). 같은 값은 한 번만 저장',
    name        VARCHAR(40) NOT NULL COMMENT '이벤트 이름(analytics 모듈의 이벤트 사전)',
    source      VARCHAR(6)  NOT NULL COMMENT 'server(@TrackUsage) 또는 client(POST /api/events)',
    user_id     BIGINT      NOT NULL COMMENT '세션 사용자 ID. FK 없음(삭제 배치가 지운다)',
    anon_id     CHAR(36)    NULL COMMENT '브라우저 기기 ID. 서버 기록은 NULL',
    screen      VARCHAR(30) NULL COMMENT '이벤트가 난 화면 이름',
    props       JSON        NULL COMMENT '속성(사전에 있는 이름만)',
    client_ts   DATETIME(3) NULL COMMENT '브라우저 시각(UTC). 서버 기록은 NULL',
    event_ts    DATETIME(3) NOT NULL COMMENT '보정한 발생 시각(UTC) = client_ts + (received_at − sent_at). 미래면 received_at',
    received_at DATETIME(3) NOT NULL COMMENT '서버가 받은 시각(UTC). 90일 보관 기준',
    late        BOOLEAN     NOT NULL DEFAULT FALSE COMMENT 'received_at − event_ts 가 3일 넘음. 저장은 하고 집계에서 뺀다',
    app_version VARCHAR(20) NULL COMMENT '프런트 버전',
    platform    VARCHAR(20) NULL COMMENT '플랫폼(web 등)',
    kst_day     DATE AS (DATE(event_ts + INTERVAL 9 HOUR)) STORED COMMENT '발생 한국 날짜(생성 컬럼)',
    PRIMARY KEY (event_id),
    KEY ix_tb_event_raw_user_day (user_id, kst_day),
    KEY ix_tb_event_raw_name_day (name, kst_day),
    KEY ix_tb_event_raw_received_at (received_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '분석 이벤트 원본. 90일 보관';

CREATE TABLE tb_user_identity (
    anon_id   CHAR(36)    NOT NULL COMMENT '브라우저 기기 ID',
    user_id   BIGINT      NOT NULL COMMENT '그 기기로 로그인한 사용자 ID',
    linked_at DATETIME(3) NOT NULL COMMENT '처음 연결된 시각(UTC). 가장 이른 사용자가 로그인 전 기록의 주인',
    PRIMARY KEY (anon_id, user_id),
    KEY ix_tb_user_identity_user (user_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '기기 ID 와 계정 연결. 탈퇴·철회 시 삭제';

CREATE TABLE tb_user_daily_activity (
    user_id             BIGINT  NOT NULL COMMENT '사용자 ID',
    kst_day             DATE    NOT NULL COMMENT '한국 날짜',
    events              INT     NOT NULL COMMENT '그날 이벤트 수(늦게 온 것 제외)',
    features            JSON    NOT NULL COMMENT '기능 이름 → 횟수. page_view 는 page_view:home 처럼 화면별',
    has_server_activity BOOLEAN NOT NULL COMMENT '서버 사용 기록·주문·리그 참여가 있었던 날(내 활동의 접속한 날)',
    has_user_activity   BOOLEAN NOT NULL COMMENT '사용자가 한 기록(서버·브라우저 이벤트)이 하나라도 있었던 날(활성 사용자 판정)',
    PRIMARY KEY (user_id, kst_day),
    KEY ix_tb_user_daily_activity_day (kst_day)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '사용자별 일간 요약. 매일 04:30 배치가 어제~사흘 전을 다시 만든다. 계정이 있는 동안 보관';

CREATE TABLE tb_user_team_daily (
    user_id        BIGINT      NOT NULL COMMENT '사용자 ID',
    kst_day        DATE        NOT NULL COMMENT '한국 날짜',
    team_code      VARCHAR(3)  NOT NULL COMMENT '구단 코드',
    views          INT         NOT NULL COMMENT '그날 구단 상세 조회 수(서버 team_view)',
    last_viewed_at DATETIME(3) NOT NULL COMMENT '그날 마지막으로 본 시각(UTC). 동점이면 최근에 본 구단',
    PRIMARY KEY (user_id, kst_day, team_code)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '사용자별 구단 조회 일간 요약. 계정이 있는 동안 보관';

CREATE TABLE tb_analytics_ingest_daily (
    kst_day  DATE       NOT NULL COMMENT '받은 한국 날짜',
    source   VARCHAR(6) NOT NULL COMMENT 'server 또는 client',
    received INT        NOT NULL DEFAULT 0 COMMENT '받아 저장한 수(같은 event_id 재전송 포함)',
    rejected JSON       NOT NULL COMMENT '거부 이유 → 개수',
    late     INT        NOT NULL DEFAULT 0 COMMENT '사흘 넘게 늦게 온 수',
    dropped  INT        NOT NULL DEFAULT 0 COMMENT '버퍼가 차거나 저장이 실패해 버린 수',
    PRIMARY KEY (kst_day, source)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '수집 상태 일간 개수. 사람을 가리키는 값이 없다. 1년 보관';

CREATE TABLE tb_job_runs (
    job_name         VARCHAR(50)  NOT NULL COMMENT '배치 작업 이름',
    locked_until     DATETIME(6)  NULL COMMENT '잠금 만료 시각(UTC). 이 시각 전이면 다른 서버는 돌지 않는다',
    locked_by        VARCHAR(100) NULL COMMENT '잠근 서버(호스트 이름 + 임의 값)',
    last_started_at  DATETIME(6)  NULL COMMENT '마지막 시작 시각(UTC)',
    last_finished_at DATETIME(6)  NULL COMMENT '마지막 완료 시각(UTC)',
    PRIMARY KEY (job_name)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '배치 작업 잠금과 마지막 실행';

INSERT INTO tb_job_runs (job_name) VALUES
    ('ANALYTICS_CONSENT_PURGE'),
    ('DAILY_ACTIVITY_SUMMARY'),
    ('ANALYTICS_RETENTION');

ALTER TABLE tb_signup_funnel_daily
    MODIFY step VARCHAR(20) NOT NULL COMMENT 'SIGNUP_START(가입 시작), SIGNUP_FAIL(카카오 인증 취소·실패), KAKAO_AUTH_OK(카카오 인증 성공), SIGNUP_DONE(가입 완료)',
    MODIFY reason VARCHAR(20) NOT NULL DEFAULT '' COMMENT 'SIGNUP_FAIL 의 이유: kakao_cancel, other. 나머지 단계는 빈 문자열';
