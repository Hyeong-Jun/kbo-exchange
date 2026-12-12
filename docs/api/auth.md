# 가입·로그인 API 계약 (2단계)

`docs/screens.md`의 USR-01, MY-01 ④, 핵심 규칙 '탈퇴', `docs/privacy-policy-draft.md` 제1조를 구현 수준으로 옮긴 것이다. 화면 설계서가 '(제안)'으로 둔 경로를 여기서 확정한다. 프런트와 백엔드는 이 파일을 기준으로 맞춘다. 바꾸려면 이 파일을 먼저 고친다.

## 흐름

```
브라우저 ─GET /api/auth/kakao──▶ 프록시 ─▶ api 서버 ─302─▶ kauth.kakao.com
브라우저 ◀─302 /api/auth/callback/kakao?code=…─ 카카오
브라우저 ─GET /api/auth/callback/kakao──▶ 프록시 ─▶ api 서버
      api 서버: 카카오 회원번호로 사용자 조회
        있음  → 세션에 로그인, tb_login_logs 기록, 302 /home
        없음  → 세션에 '가입 대기(카카오 회원번호)'만 저장, 302 /signup/consent
브라우저 ─POST /api/signup──▶ 사용자·약관 동의·사용 통계 동의를 한 트랜잭션으로 생성, 세션 로그인, 로그인 기록
```

- 브라우저는 백엔드를 직접 부르지 않는다. 모두 같은 출처의 `/api/...`이고 프런트 프록시(`app/api/[...path]/route.ts`)가 `BACKEND_URL`로 넘긴다. 카카오 Redirect URI도 프런트 출처(`APP_BASE_URL`)다.
- 카카오에서는 **회원번호(id)만** 받는다. 닉네임·프로필·이메일 scope를 요청하지 않는다(처리방침 제1조).
- 세션은 서버 세션 + HttpOnly 쿠키다. 쿠키 이름 `SESSION`, `SameSite=Lax`, `Path=/`, 운영에서는 `Secure`. 세션 저장소는 Spring Session JDBC(`tb_spring_session`, `tb_spring_session_attributes`).
- CSRF: 쿠키 `XSRF-TOKEN`(HttpOnly 아님)을 내려 주고, 프런트는 상태를 바꾸는 요청(POST/PUT/DELETE)에 `X-XSRF-TOKEN` 헤더로 돌려 보낸다. 모든 응답이 쿠키를 내리지만, 처음 한 번은 `GET /api/auth/csrf`를 불러 보장한다. 헤더가 없거나 쿠키와 다르면 403 `FORBIDDEN`.
- 미인증 요청은 401 `UNAUTHORIZED`(JSON). 로그인 페이지로 302 보내지 않는다. 모든 오류는 `{ code, message }`.
- 카카오 키(`KAKAO_CLIENT_ID`, `KAKAO_CLIENT_SECRET`)가 없으면 api 서버는 뜨지만 `/api/auth/kakao`가 카카오에서 실패한다. 다른 API는 그대로 동작한다.

## 엔드포인트

| 메서드·경로 | 인증 | 요청 | 응답 |
| --- | --- | --- | --- |
| `GET /api/auth/kakao` | 없음 | `?next=/leagues/join/{inviteCode}` (선택, 같은 출처 경로만) | 302 카카오 인가 페이지. `next`는 세션에 보관 |
| `GET /api/auth/callback/kakao` | 없음 | 카카오가 붙여 주는 `code`, `state` | 기존 회원: 302 `next` 또는 `/home`. 새 회원: 302 `/signup/consent`. 실패: 302 `/login?error=kakao`. 탈퇴 처리된 회원(삭제 배치 전): 로그인하지 않고 302 `/login?error=withdrawn` |
| `GET /api/auth/csrf` | 없음 | | 204, `XSRF-TOKEN` 쿠키 |
| `GET /api/auth/signup-state` | 가입 대기 세션 | | 200 `{ "pending": true, "termsVersion": "2026-12-01" }`. 대기 세션이 없으면 `{ "pending": false }` |
| `POST /api/signup` | 가입 대기 세션 | `{ "nickname": "야구광", "agreements": { "age": true, "terms": true, "privacy": true, "analytics": false }, "termsVersion": "2026-12-01" }`. 네 동의 값 모두 필수(boolean), `nickname` 필수(아래 '닉네임 규칙') | 201 `{ "userId": 1, "next": "/leagues/new" }`. 필수 3개 중 하나라도 false → 400 `REQUIRED_AGREEMENT_MISSING` "필수 약관에 모두 동의해야 가입할 수 있어요.". 닉네임이 규칙에 맞지 않음 → 400 `INVALID_NICKNAME`. 값이 빠진 본문(닉네임 없음 포함) → 400 `INVALID_REQUEST`. 대기 세션 없음 → 401 `SIGNUP_SESSION_MISSING`. `termsVersion`이 현재 버전과 다르면 409 `TERMS_VERSION_OUTDATED`. 성공하면 세션 ID가 바뀌고 새 `SESSION` 쿠키가 내려온다 |
| `GET /api/me` | 로그인 | | 200 `{ "userId": 1, "nickname": null, "analyticsConsent": "OFF", "isInternal": false, "createdAt": "2026-12-10T01:23:45Z" }`. 미로그인 401 |
| `PUT /api/me/nickname` | 로그인 | `{ "nickname": "야구광" }` | 200 `{ "nickname": "야구광" }`(앞뒤 공백을 잘라 저장한 값). 규칙에 맞지 않음 → 400 `INVALID_NICKNAME`. 값이 없음 → 400 `INVALID_REQUEST`. 순위·멤버 목록은 저장된 값을 바로 읽는다(MY-01 ⑤) |
| `POST /api/auth/logout` | 로그인 | | 204. 세션 무효화, `SESSION` 쿠키 삭제 |

- 가입 완료 뒤 `next`: 세션에 초대 링크 경로가 있으면 그 경로, 없으면 `/leagues/new`(USR-01 ④. 리그 화면은 3단계에서 만든다. 그때까지 프런트는 `/home`으로 보내도 된다).
- 오류 응답은 모두 `{ "code": "UPPER_SNAKE", "message": "사용자에게 보여 줄 한국어 문장" }`.
- 닉네임 규칙(2026-12-12. 2~10자·중복 허용은 사용자 확정, 허용 문자는 임시로 정함 → decisions-pending): 앞뒤 공백을 자른 뒤 한글(완성형 가-힣)·영문·숫자만, 2~10자(`^[가-힣A-Za-z0-9]{2,10}$`). 가운데 공백과 특수문자는 받지 않는다. 다른 사람과 같아도 된다(유일 제약 없음). 서버와 프런트가 같은 규칙으로 검사하고, `INVALID_NICKNAME` 문구는 "닉네임은 한글·영문·숫자 2~10자로 정해 주세요.". 닉네임은 분석 기록에 넣지 않는다(`docs/analytics-design.md`).
- 닉네임이 없는 계정(이 규칙 전에 가입한 개발용 계정)은 `nickname: null`로 주고, 화면은 순위·멤버 목록에서 `멤버 {userId}`, 마이에서 '나'로 대신 표시한다.
- 가입 전 이탈 집계: 카카오 콜백에서 새 회원이면 `tb_signup_funnel_daily(kst_day, step='KAKAO_AUTH_OK')`, 가입 완료 시 `step='SIGNUP_DONE'`의 `cnt`를 1 올린다. 사람을 가리키는 값은 넣지 않는다(USR-01 로그 규칙).

## 테이블 (Flyway V2)

모두 `tb_` 접두사, utf8mb4_unicode_ci, InnoDB, 시각은 `DATETIME(6)` UTC.

| 테이블 | 컬럼 | 비고 |
| --- | --- | --- |
| `tb_users` | `id` BIGINT PK AI, `kakao_id` VARCHAR(64) NOT NULL UNIQUE, `nickname` VARCHAR(20) NULL, `is_internal` BOOLEAN NOT NULL DEFAULT FALSE, `invited_by` BIGINT NULL, `created_at` DATETIME(6) NOT NULL, `withdrawn_at` DATETIME(6) NULL | `is_internal`은 분석 설계 요구. `invited_by`는 MY-01 ④(탈퇴 시 비움). `withdrawn_at`이 있으면 즉시 순위에서 빠지고 다음 날 배치가 지운다. 닉네임은 가입 때 받지만, 규칙 전에 가입한 계정이 있어 컬럼은 NULL 허용으로 둔다 |
| `tb_user_agreements` | `id` BIGINT PK AI, `user_id` BIGINT NOT NULL FK, `agreement_type` VARCHAR(20) NOT NULL (`AGE`, `TERMS`, `PRIVACY`), `version` VARCHAR(20) NOT NULL, `agreed_at` DATETIME(6) NOT NULL | 동의한 약관 버전 저장(USR-01 ②). (user_id, agreement_type) 유일 |
| `tb_analytics_consent` | `user_id` BIGINT PK FK, `state` VARCHAR(3) NOT NULL (`ON`, `OFF`), `changed_at` DATETIME(6) NOT NULL | `docs/analytics-design.md`의 `analytics_consent` |
| `tb_login_logs` | `id` BIGINT PK AI, `user_id` BIGINT NOT NULL(FK 없음), `logged_in_at` DATETIME(6) NOT NULL, `ip` VARCHAR(45) NOT NULL | 탈퇴 뒤에도 3개월 남아야 하므로 FK를 걸지 않는다. `logged_in_at` 인덱스(만료 삭제용) |
| `tb_signup_funnel_daily` | `kst_day` DATE, `step` VARCHAR(20), `reason` VARCHAR(20) NOT NULL DEFAULT '', `cnt` INT NOT NULL, PK(kst_day, step, reason) | `docs/analytics-design.md` 표. 개수만 담는다 |
| `tb_spring_session`, `tb_spring_session_ATTRIBUTES` | Spring Session JDBC 표준 스키마(MySQL/MariaDB용)를 `tb_` 이름으로 | `spring.session.jdbc.initialize-schema=never`, `table-name=tb_spring_session`. 속성 테이블 이름은 Spring Session이 `<세션 테이블>_ATTRIBUTES`로 쿼리하므로 그 대소문자를 그대로 쓴다(Linux MariaDB는 테이블 이름 대소문자를 구분한다) |

## 로그인 기록

- 기록 시점: 카카오 콜백에서 기존 회원 로그인, 가입 완료 직후. 로그아웃은 기록하지 않는다.
- IP: api 서버는 프록시 뒤에 있다. `server.forward-headers-strategy=native`로 신뢰하는 프록시(기본값: 사설·루프백 대역)의 `X-Forwarded-For`만 반영하고 `request.getRemoteAddr()`를 저장한다. 프런트 프록시는 받은 `X-Forwarded-For`를 그대로 넘긴다(배포 환경의 앞단이 채운다).
- 보관: `batch` 서버가 매일 04:10 KST에 `logged_in_at < now - 3개월`인 행을 지운다(통신비밀보호법 3개월). 날짜 경계는 한국 시간이다.

## 설정 (환경 변수)

| 변수 | 쓰는 곳 | 비고 |
| --- | --- | --- |
| `KAKAO_CLIENT_ID` | api | 카카오 REST API 키 |
| `KAKAO_CLIENT_SECRET` | api | 카카오 Client Secret(콘솔에서 '사용함'으로) |
| `APP_BASE_URL` | api | 프런트 출처. 로컬 `http://localhost:3000`. Redirect URI는 `{APP_BASE_URL}/api/auth/callback/kakao` |
| `BACKEND_URL` | 프런트 | 로컬 `http://localhost:8080` |

카카오 개발자 콘솔에 등록할 것: 플랫폼 Web 사이트 도메인 `http://localhost:3000`, 카카오 로그인 Redirect URI `http://localhost:3000/api/auth/callback/kakao`, 동의 항목은 아무것도 켜지 않는다(회원번호는 기본 제공).

## 약관 버전

- 현재 버전은 api 설정 `app.terms.version`(기본 `2026-12-01`)이고 `GET /api/auth/signup-state`로 내려 준다. 프런트는 그 값을 그대로 `POST /api/signup`에 보낸다.
- 약관·처리방침 본문은 프런트 정적 페이지 `/terms`, `/privacy`. 처리방침 본문은 `docs/privacy-policy-draft.md`의 초안 전문을 쓰고 빈칸은 그대로 `[ ]`로 둔다(공개 전에 채운다).
