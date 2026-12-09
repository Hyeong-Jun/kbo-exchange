-- 2단계: 가입과 로그인. docs/api/auth.md '테이블' 표가 기준이다.
-- 모든 실제 테이블은 tb_로 시작한다. 시각은 DATETIME(6) UTC, 날짜(kst_day)는 한국 날짜다.

-- 사용자(논리 이름 users). 카카오에서는 회원번호만 받는다(처리방침 제1조).
CREATE TABLE tb_users (
    id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '사용자 ID',
    kakao_id     VARCHAR(64)  NOT NULL COMMENT '카카오 회원번호. 카카오에서 받는 유일한 값',
    nickname     VARCHAR(20)  NULL COMMENT '직접 정한 닉네임. 입력 화면이 아직 설계에 없어 NULL 허용',
    is_internal  BOOLEAN      NOT NULL DEFAULT FALSE COMMENT '내부·테스트 계정. 분석 지표에서 뺀다',
    invited_by   BIGINT       NULL COMMENT '초대한 사용자 ID. 그 사람이 탈퇴하면 비운다(MY-01 ④)',
    created_at   DATETIME(6)  NOT NULL COMMENT '가입 시각(UTC). 분석의 가입 기준',
    withdrawn_at DATETIME(6)  NULL COMMENT '탈퇴 시각(UTC). 있으면 즉시 순위에서 빠지고 다음 날 배치가 지운다',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_users_kakao_id (kakao_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '사용자. 카카오 회원번호와 닉네임만 둔다';

-- 약관 동의 기록. 동의한 약관 버전을 남긴다(USR-01 ②). 사용자가 지워지면 함께 지워진다.
CREATE TABLE tb_user_agreements (
    id             BIGINT      NOT NULL AUTO_INCREMENT COMMENT '동의 기록 ID',
    user_id        BIGINT      NOT NULL COMMENT '사용자 ID',
    agreement_type VARCHAR(20) NOT NULL COMMENT 'AGE(만 14세 이상), TERMS(이용약관), PRIVACY(개인정보 수집·이용)',
    version        VARCHAR(20) NOT NULL COMMENT '동의한 약관 버전',
    agreed_at      DATETIME(6) NOT NULL COMMENT '동의 시각(UTC)',
    PRIMARY KEY (id),
    UNIQUE KEY uk_tb_user_agreements_user_type (user_id, agreement_type),
    CONSTRAINT fk_tb_user_agreements_user FOREIGN KEY (user_id) REFERENCES tb_users (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '필수 약관 동의 기록(버전, 일시)';

-- 사용 통계(선택) 동의 상태. docs/analytics-design.md의 analytics_consent.
CREATE TABLE tb_analytics_consent (
    user_id    BIGINT      NOT NULL COMMENT '사용자 ID',
    state      VARCHAR(3)  NOT NULL COMMENT 'ON 또는 OFF. 기본값은 OFF',
    changed_at DATETIME(6) NOT NULL COMMENT '마지막으로 바뀐 시각(UTC). 철회 시 이 시각 이전 기록을 지운다',
    PRIMARY KEY (user_id),
    CONSTRAINT fk_tb_analytics_consent_user FOREIGN KEY (user_id) REFERENCES tb_users (id) ON DELETE CASCADE
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '사용 통계 동의 상태. 사용자 1명이 1행';

-- 로그인 기록(논리 이름 login_log). 통신비밀보호법에 따라 3개월 보관하고 batch가 지운다.
-- 탈퇴 뒤에도 남아야 하므로 tb_users에 FK를 걸지 않는다.
CREATE TABLE tb_login_logs (
    id           BIGINT      NOT NULL AUTO_INCREMENT COMMENT '기록 ID',
    user_id      BIGINT      NOT NULL COMMENT '사용자 ID. FK 없음(탈퇴 뒤에도 3개월 보관)',
    logged_in_at DATETIME(6) NOT NULL COMMENT '접속 시각(UTC)',
    ip           VARCHAR(45) NOT NULL COMMENT '접속 IP(IPv6까지 45자)',
    PRIMARY KEY (id),
    KEY ix_tb_login_logs_logged_in_at (logged_in_at),
    KEY ix_tb_login_logs_user_id (user_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '로그인 기록(접속 일시, IP). 3개월 보관';

-- 가입 전 이탈 집계. 사람을 가리키는 값이 없고 날짜별 개수만 담는다(USR-01 로그 규칙).
CREATE TABLE tb_signup_funnel_daily (
    kst_day DATE        NOT NULL COMMENT '한국 날짜',
    step    VARCHAR(20) NOT NULL COMMENT 'KAKAO_AUTH_OK(카카오 인증 성공), SIGNUP_DONE(가입 완료)',
    reason  VARCHAR(20) NOT NULL DEFAULT '' COMMENT '이유. 지금은 빈 문자열',
    cnt     INT         NOT NULL COMMENT '개수',
    PRIMARY KEY (kst_day, step, reason)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '가입 퍼널 일간 개수. 1년 보관';

-- Spring Session JDBC 스키마(spring-session-jdbc의 schema-mysql.sql)를 tb_ 이름으로 옮긴 것.
-- 컬럼은 Spring Session이 쿼리에 그대로 쓰므로 바꾸지 않는다.
CREATE TABLE tb_spring_session (
    PRIMARY_ID            CHAR(36)     NOT NULL COMMENT 'Spring Session 내부 ID',
    SESSION_ID            CHAR(36)     NOT NULL COMMENT '쿠키에 실리는 세션 ID',
    CREATION_TIME         BIGINT       NOT NULL COMMENT '생성 시각(epoch ms)',
    LAST_ACCESS_TIME      BIGINT       NOT NULL COMMENT '마지막 접근 시각(epoch ms)',
    MAX_INACTIVE_INTERVAL INT          NOT NULL COMMENT '만료까지 비활성 허용 시간(초)',
    EXPIRY_TIME           BIGINT       NOT NULL COMMENT '만료 시각(epoch ms)',
    PRINCIPAL_NAME        VARCHAR(100) NULL COMMENT '로그인한 사용자 이름(사용자 ID 문자열)',
    CONSTRAINT pk_tb_spring_session PRIMARY KEY (PRIMARY_ID)
) ENGINE = InnoDB
  ROW_FORMAT = DYNAMIC
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '서버 세션(Spring Session JDBC)';

CREATE UNIQUE INDEX ix_tb_spring_session_session_id ON tb_spring_session (SESSION_ID);
CREATE INDEX ix_tb_spring_session_expiry_time ON tb_spring_session (EXPIRY_TIME);
CREATE INDEX ix_tb_spring_session_principal_name ON tb_spring_session (PRINCIPAL_NAME);

-- Spring Session은 속성 테이블 이름을 '<세션 테이블>_ATTRIBUTES'로 만들어 쿼리한다.
-- Linux MariaDB는 테이블 이름 대소문자를 구분하므로 그 이름을 그대로 쓴다(Windows는 소문자로 저장되지만 구분하지 않는다).
CREATE TABLE tb_spring_session_ATTRIBUTES (
    SESSION_PRIMARY_ID CHAR(36)     NOT NULL COMMENT 'tb_spring_session.PRIMARY_ID',
    ATTRIBUTE_NAME     VARCHAR(200) NOT NULL COMMENT '속성 이름',
    ATTRIBUTE_BYTES    BLOB         NOT NULL COMMENT '직렬화된 속성 값',
    CONSTRAINT pk_tb_spring_session_attributes PRIMARY KEY (SESSION_PRIMARY_ID, ATTRIBUTE_NAME),
    CONSTRAINT fk_tb_spring_session_attributes_session FOREIGN KEY (SESSION_PRIMARY_ID)
        REFERENCES tb_spring_session (PRIMARY_ID) ON DELETE CASCADE
) ENGINE = InnoDB
  ROW_FORMAT = DYNAMIC
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_unicode_ci
  COMMENT = '서버 세션 속성(Spring Session JDBC)';
