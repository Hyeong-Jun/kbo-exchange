# 7단계 API 계약: 사용자 행동 분석

`docs/analytics-design.md`(설계)와 화면 설계서 USR-01~04, ADM-01, 각 화면의 '로그' 줄을 구현 수준으로 옮긴 것이다. 프런트와 백엔드가 같은 파일을 본다. 설계와 이 문서가 다르면 이 문서가 나중 결정이다.

## 사용자가 정한 것 (2026-12-12)

| 항목 | 결정 |
| --- | --- |
| 구조 | 모놀리스 안 모듈. `analytics` 모듈이 같은 DB를 쓴다. 업무 코드(domain)는 analytics를 모르고, 알려야 할 일은 스프링 이벤트로만 낸다. 떼어낼 때의 경로는 README '구조 결정'에 적는다 |
| 웹 푸시 | 7단계 뒤로 미룬다. `push_permission`, `push_open`, `push_messages` 테이블, ADM-01 기능 사용률의 '알림으로 들어옴', MY-01 '알림 설정'(계속 '준비 중')은 이번에 만들지 않는다 |
| 지표 쿼리 | 네이티브 SQL(`JdbcClient`). QueryDSL은 넣지 않는다(필터가 바뀌는 첫 동적 쿼리가 나올 때) |
| 부하 측정 | k6를 이 PC에 설치(winget)해 수집 API를 로컬에서 재고 README에 기준치로 적는다 |

## 모듈과 의존

- `analytics` 모듈(`com.kboexchange.analytics`): 이벤트 사전, 수집·검증, `@TrackUsage`와 Aspect, 메모리 버퍼와 비동기 저장, 식별자 연결, 수집 상태 카운터, 일간 요약, 지표 쿼리, 내 활동 조회, 분석 데이터 삭제. `analytics → domain`만 의존한다.
- 컨트롤러는 지금처럼 `api` 모듈에 둔다. 배치 작업(스케줄)은 `batch` 모듈에 두고 analytics 서비스를 부른다.
- 사용 통계 동의(`tb_analytics_consent`)는 가입 트랜잭션에 들어가는 업무 데이터라 지금처럼 domain `user`에 둔다. analytics는 그것을 읽기만 한다.
- domain `analytics` 패키지(가입 퍼널 개수, 2단계)는 analytics 모듈로 옮긴다. domain에서 부르는 곳이 있으면 스프링 이벤트로 바꾼다(decisions-pending 2단계 백엔드 1번).
- 마이그레이션은 지금처럼 domain `db/migration`에 V9부터 잇는다. 이력을 한 줄로 두고 모든 모듈 테스트 DB에 같은 테이블이 생기게 한다.
- ArchUnit: domain이 `com.kboexchange.analytics`를 쓰지 않는다, analytics가 api·batch를 쓰지 않는다.

## 테이블 (V9)

| 테이블 | 컬럼 |
| --- | --- |
| `tb_event_raw` | `event_id` CHAR(36) PK(UUID v7 문자열), `name` VARCHAR(40), `source` VARCHAR(6)(server, client), `user_id` BIGINT NOT NULL(FK 없음. 삭제 배치가 지운다), `anon_id` CHAR(36) NULL(서버 기록은 NULL), `screen` VARCHAR(30) NULL, `props` JSON NULL, `client_ts` DATETIME(3) NULL, `event_ts` DATETIME(3), `received_at` DATETIME(3), `late` BOOLEAN, `app_version` VARCHAR(20) NULL, `platform` VARCHAR(20) NULL, `kst_day` DATE 생성 컬럼(`DATE(event_ts + INTERVAL 9 HOUR)`, STORED). 인덱스 `(user_id, kst_day)`, `(name, kst_day)`, `(received_at)` |
| `tb_user_identity` | `(anon_id, user_id)` PK, `linked_at` DATETIME(3) |
| `tb_user_daily_activity` | `(user_id, kst_day)` PK, `events` INT, `features` JSON(기능 이름 → 횟수. `page_view`는 `page_view:home`처럼 화면별), `has_server_activity` BOOLEAN(서버 사용 기록·주문·리그 참여가 있었던 날), `has_user_activity` BOOLEAN(사용자가 한 기록이 하나라도 있었던 날. 활성 사용자 판정용) |
| `tb_user_team_daily` | `(user_id, kst_day, team_code)` PK, `views` INT, `last_viewed_at` DATETIME(3)(동점이면 최근에 본 구단) |
| `tb_analytics_ingest_daily` | `(kst_day, source)` PK, `received` INT, `rejected` JSON(이유 → 개수), `late` INT, `dropped` INT |
| `tb_job_runs` | 배치 잠금과 마지막 실행. `job_name` PK, `locked_until` DATETIME(6) NULL, `locked_by` VARCHAR(100) NULL, `last_started_at`, `last_finished_at` DATETIME(6) NULL |
| `tb_signup_funnel_daily` (있음) | `step`에 `SIGNUP_START`, `SIGNUP_FAIL`을 더한다(`reason`: `kakao_cancel`, `other`). 컬럼 주석만 바꾼다 |

- 시각은 UTC `DATETIME(3)`. 한 주는 KST 월요일 시작.
- 운영자의 ADM-01 접속 기록은 `tb_admin_audit_logs`에 `action = ANALYTICS_VIEW`, `target_type = SCREEN`, `target_id = 0`(컬럼이 NOT NULL이라), `detail = {"screen":"ADM-01","range":"4w"}`, IP로 남긴다. 지우지 않는다(1년 이상 보관).

## 이벤트 사전

코드 한 곳(analytics 모듈)에 이름, 출처, `actor`, 속성(이름·형식·최대 길이·허용 값)을 정의한다. 수집은 사전에 없는 이름·속성을 거부한다. 앱이 시작할 때 모든 `@TrackUsage` 이름이 사전의 서버 이벤트인지 검사한다. 모든 항목의 `actor`는 `user`다(시스템이 한 일은 업무 테이블에서 읽는다).

**서버** (`@TrackUsage`, 응답이 2xx일 때만)

| 이벤트 | 붙는 곳 | 속성 |
| --- | --- | --- |
| `team_view` | `GET /api/teams/{teamId}` | `team_code`, `from`(쿼리 `?from=` 값: `list`, `ranking`, `home`. 없거나 모르는 값이면 속성 없음) |
| `ranking_view` | `GET /api/leagues/{leagueId}/ranking` | `scope`: `league` |
| `league_view` | `GET /api/leagues/{leagueId}` | `league_id` |
| `my_activity_view` | `GET /api/me/activity` | 없음 |

**브라우저** (`POST /api/events`)

| 이벤트 | 언제 | 속성 |
| --- | --- | --- |
| `page_view` | 화면 진입 | `screen`(아래 화면 이름), `from_screen`(직전 화면, 없으면 생략) |
| `menu_click` | 하단 탭, 시세 정렬, 마이 메뉴 | `menu`: `tab`, `sort`, `my_menu`. `target`: 탭(`home`, `market`, `league`, `my`), 정렬 키, 마이 메뉴(`activity`, `privacy`, `league`, `logout`, `withdraw`, `nickname`) |
| `invite_share` | 초대 공유 버튼 | `league_id`, `invite_id`, `channel`(`share_sheet`, `copy`) |
| `order_submit` | 매수·매도 확정 버튼 | `client_order_id`, `side`(`BUY`, `SELL`), `team_code` |
| `season_share` | 공유 시트에서 대상을 골랐을 때(share() 성공), 저장이 끝났을 때 | `method`(`share_sheet`, `download`), `season`(연도), `mid_season`(boolean) |

화면 이름(`screen`): `invite`, `home`, `market`, `team_detail`, `league`, `leagues`, `my`, `my_activity`, `season_card`. 가입 전 화면(로그인, 약관 동의)은 기록하지 않는다. 가입 전 이탈은 개수 API로만 센다. USR-03(`/my/privacy`)과 관리자 화면도 기록하지 않는다. 이벤트의 공통 `screen` 필드는 없으면 필드째 뺀다.

## 수집 API

`POST /api/events`. 로그인 필수(아니면 401), CSRF 헤더 필요.

```json
{
  "sentAt": "2026-04-05T09:30:12.345Z",
  "events": [
    {
      "eventId": "0190f1e2-...",
      "name": "page_view",
      "anonId": "0190f1e1-...",
      "screen": "home",
      "clientTs": "2026-04-05T09:30:01.000Z",
      "props": { "screen": "home" },
      "appVersion": "0.1.0",
      "platform": "web",
      "preLogin": false
    }
  ]
}
```

- 응답 200 `{ "accepted": 19, "rejected": [{ "eventId": "…", "reason": "UNKNOWN_EVENT" }], "consent": "ON" }`. 이유: `UNKNOWN_EVENT`, `INVALID_PROPS`, `TOO_LONG`, `INVALID_FORMAT`, `OTHER_USER_DEVICE`. 같은 `eventId` 재전송은 `accepted`로 센다(저장은 한 번).
- 사용 통계가 꺼진 사용자면 아무것도 저장하지 않고 200 `{ "accepted": 0, "rejected": [], "consent": "OFF" }`. 트래커는 이것을 받으면 멈추고 큐를 비운다.
- 50개 넘음, 본문 64KB 넘음, JSON이 아님 → 400 `INVALID_BATCH`(아무것도 저장하지 않음). 이벤트 하나가 틀리면 그것만 거부한다.
- 요청 한도: 로그인 사용자당 1분에 30번. 넘으면 429 `TOO_MANY_REQUESTS`(트래커는 간격을 늘려 다시 보낸다). 메모리 카운터다(서버 여러 대면 그때 다시 본다).
- `user_id`는 세션 사용자로 정한다. 본문의 `user_id`·`userId`는 무시한다.
- 시각 보정: `event_ts = clientTs + (received_at − sentAt)`. 미래면 `received_at`. `received_at − event_ts`가 3일 넘으면 `late = true`(저장은 하고 집계에서 뺀다).
- 식별자 연결: 받은 묶음의 `anonId`마다 `(anonId, 세션 사용자)`를 `tb_user_identity`에 넣는다(있으면 그대로). `preLogin = true`인 이벤트는 그 `anonId`에 처음 연결된 사용자가 세션 사용자일 때만 받고, 아니면 `OTHER_USER_DEVICE`로 거부한다.
- 저장: `INSERT … ON DUPLICATE KEY UPDATE event_id = event_id`. 업무 트랜잭션과 상관없다.
- 수집 상태: 받은 수, 이유별 거부 수, 늦게 온 수를 출처별(`server`, `client`)로 메모리에 세다가 버퍼와 함께 `tb_analytics_ingest_daily`에 더한다.

### 가입 전 이탈 개수

`POST /api/events/signup`. 로그인 없이 부른다(CSRF 헤더는 필요). 본문 `{ "step": "start" | "fail", "reason": "kakao_cancel" | "other" }`(`start`에는 `reason`이 없다. `fail`의 모르는 `reason`은 `other`로 센다). 204. `step`이 둘 다 아니면 400 `INVALID_REQUEST`. `tb_signup_funnel_daily`에 날짜별로 1을 더할 뿐이고 아무 식별자도 남기지 않는다.

- 브라우저는 이 기기에서 로그인을 끝낸 적이 없을 때(localStorage 표시가 없을 때)만 보낸다. 카카오 버튼이 가입과 로그인에 같이 쓰여서, 이미 계정이 있는 사람의 로그인을 '가입 시작'으로 세지 않으려는 것이다.
- `start`: 카카오 버튼을 눌렀을 때. `fail`: 카카오 인증이 취소·실패해 로그인 화면으로 돌아왔을 때(취소면 `kakao_cancel`, 나머지 `other`).
- 서버는 카카오 인증 실패 때 사용자가 취소했으면(OAuth 오류 `access_denied`) `/login?error=kakao_cancel`, 그 밖이면 지금처럼 `/login?error=kakao`로 보낸다. 프런트는 이 값으로 `reason`을 정하고, 실패 안내는 둘 다 지금 문구를 쓴다. 탈퇴 회원(`error=withdrawn`)은 이탈로 세지 않는다.
- 남용 방지: IP당 1분에 10번(메모리, IP는 저장하지 않음). 넘으면 204로 받고 세지 않는다.
- `KAKAO_AUTH_OK`, `SIGNUP_DONE`은 지금처럼 서버가 센다.

## `@TrackUsage`

- 컨트롤러의 요청 진입 메서드에만 붙인다. Aspect는 메서드가 정상으로 끝난 뒤 이벤트를 버퍼에 넣는다(예외면 넣지 않는다).
- 건너뜀: 로그인 안 함, 사용 통계가 `ON`이 아님(요청마다 DB의 현재 값. 철회 즉시 멈춘다).
- 같은 사용자의 같은 이벤트(이름 + 속성)가 10초 안에 다시 오면 한 번으로 센다.
- 버퍼: 크기 10,000의 메모리 큐. 1초마다 묶어 저장한다. 가득 차면 버리고, 저장이 실패하면 그 묶음을 버리고, 둘 다 `dropped`로 센다. 재시작하면 남은 것은 잃는다.

## 사용 통계 동의 API

| 경로 | 요청 | 응답 |
| --- | --- | --- |
| `GET /api/me/analytics-consent` | — | 200 `{ "state": "ON" \| "OFF", "changedAt", "deletionPending": false }` |
| `PUT /api/me/analytics-consent` | `{ "state": "ON" \| "OFF" }`, CSRF | 200 위와 같음. 같은 값이면 바꾸지 않는다(`changedAt` 그대로) |

- 동의 행이 없는 사용자(2단계 전 가입 등)는 `{ "state": "OFF", "changedAt": null, "deletionPending": false }`.
- `deletionPending`: `state = OFF`이고 `changedAt`이 철회 삭제 작업(`tb_job_runs`)의 마지막 완료 시각보다 뒤.
- OFF로 바꾸면 그 순간부터 서버 기록이 멈추고, 다음 철회 삭제 작업이 그 사용자의 `tb_event_raw`, `tb_user_identity`, `tb_user_daily_activity`, `tb_user_team_daily`를 모두 지운다. 다시 켜도 지운 기간은 돌아오지 않는다.

## 내 활동 API

`GET /api/me/activity?leagueId=&season=`. `leagueId` 필수(멤버가 아니면 403 `NOT_LEAGUE_MEMBER`). `season`은 연도, 기본은 올해(KST). `@TrackUsage("my_activity_view")`.

- 시즌 = 그해 1월 1일 ~ 12월 31일(KST). 1월 1일에 자금과 보유가 초기화되므로 거래·배당은 그해 것만 센다.

```json
{
  "season": 2027,
  "asOf": "2027-05-03",
  "seasonState": "PRE_SEASON" | "IN_SEASON" | "OFF_SEASON",
  "league": { "leagueId": 1, "name": "우리 동네 야구단", "memberCount": 6 },
  "returnPct": 12.4,
  "rank": 2,
  "returnSeries": [{ "date": "2027-04-01", "returnPct": 0.8, "rank": 3 }],
  "trades": { "total": 23, "buys": 15, "sells": 8 },
  "dividends": { "total": 18400, "topTeam": { "teamId": 1, "code": "LG", "shortName": "LG", "amount": 6200 } },
  "topBoughtTeams": [{ "teamId": 1, "code": "LG", "shortName": "LG", "buyCount": 6 }],
  "bestTeam": { "teamId": 1, "code": "LG", "shortName": "LG", "profit": 54000, "returnPct": 18.2 },
  "activeDays": 41,
  "longestStreak": 9,
  "topViewedTeam": { "teamId": 3, "code": "SSG", "shortName": "SSG", "views": 57 },
  "analyticsConsent": "ON"
}
```

- `asOf`: 일간 요약이 만든 가장 최근 날짜(그 시즌 안). 없으면 null.
- `seasonState`: 올해면 `docs/api/settlement.md` '시즌 상태'와 같다(`SeasonProgressService`). 지난해면 `OFF_SEASON`.
- `returnPct`, `rank`, `returnSeries`: 그 시즌의 그 리그 `tb_rank_snapshots`(날짜 오름차순). 없으면 null과 빈 배열.
- `trades`: 그 시즌 `FILLED` 주문. `dividends`: `tb_member_settlements.dividend_amount` 합계(설계의 `dividends` 테이블은 이것이다). `topTeam`은 배당을 가장 많이 준 구단(0이면 null).
- `topBoughtTeams`: 매수 체결 횟수 상위 3(동점이면 구단 번호 순).
- `bestTeam`: 구단별 (매도 실현 손익 + 지금 보유 평가 손익 + 배당)이 가장 큰 구단. 실현 손익은 평균 단가 방식(4단계 보유 평균 단가와 같다). `returnPct` = 손익 ÷ 그 구단 매수 금액 합계 × 100. 거래가 없으면 null.
- `activeDays`, `longestStreak`, `topViewedTeam`: 사용 통계가 `ON`이 아니면 셋 다 null(0과 다르다). `activeDays` = `has_server_activity` 날 수, `longestStreak` = 가장 긴 연속일, `topViewedTeam` = `tb_user_team_daily` 합계 1위(동점이면 `last_viewed_at`이 늦은 쪽).

## 관리자 분석 API

`GET /api/admin/analytics?range=4w|12w|season`(기본 `4w`). ADMIN만(5단계와 같은 권한 확인, 아니면 403). 범위마다 5분 캐시. 부를 때마다 접속 기록을 남긴다(위 '테이블').

```json
{
  "asOf": "2027-05-04T04:31:10Z",
  "range": "4w",
  "cohortFrom": "2027-04-05",
  "cohortTo": "2027-05-02",
  "warning": false,
  "summary": {
    "dau": { "value": 41, "previous": 37, "trend": "UP" | "DOWN" | "SIMILAR" },
    "wau": { "value": 63, "previous": 60, "trend": "SIMILAR" },
    "mau": { "value": 88, "previous": null, "trend": null },
    "d7": { "numerator": 12, "denominator": 20, "pct": 60.0, "display": "60%", "previous": null, "trend": null }
  },
  "funnel": {
    "eligible": 20,
    "steps": [{ "step": "SIGNUP" | "LEAGUE" | "FIRST_FILL" | "SECOND_FILL" | "HELD_AT_SETTLEMENT", "count": 20, "denominator": 20, "pct": 100.0, "display": "20/20명" }],
    "lowestStep": "SECOND_FILL"
  },
  "signupDropoff": { "start": 40, "kakaoCancel": 6, "leftAtConsent": 3, "other": 1, "done": 30 },
  "ingest": {
    "kstDay": "2027-05-03",
    "serverEvents": 1200, "clientEvents": 3400, "dropped": 0,
    "rejected": { "UNKNOWN_EVENT": 2 }, "lateRatio": 0.4,
    "summaryFinishedAt": "2027-05-04T04:31:10Z", "warning": false
  },
  "retention": {
    "rows": [{ "cohort": "2027-W14", "label": "4월 5일 주", "size": 12, "cells": [{ "week": 1, "active": 8, "size": 12, "pct": 66.7, "display": "67%", "level": "HIGH" | "MID" | "LOW" | null }] }],
    "hiddenCount": 3
  },
  "featureUsage": [{ "feature": "team_view", "users": 30, "pct": 73.2, "diff": "+3명" | "비슷" }],
  "gameDay": {
    "days": [{ "date": "2027-05-03", "dau": 41, "hasGame": true }],
    "afterGameRatio": 38.5
  }
}
```

- 계산 규칙은 `docs/analytics-design.md` '지표 정의와 집계', '작은 표본 규칙'과 ADM-01 ①~⑨를 따른다. `is_internal` 계정과 사용 통계가 지금 `ON`이 아닌 사용자는 모든 분모·분자에서 뺀다.
- 활성 사용자 = 그날 `has_user_activity`이거나 주문(거절 포함)·리그 참여를 한 사용자.
- 비율(`pct`, `lateRatio`, `afterGameRatio`, `featureUsage[].pct`)은 퍼센트(0~100, 소수 첫째 자리)다. `display`는 작은 표본 규칙을 적용한 문자열이다: 분모 0이면 `"—"`, 10명 미만이면 `"3/7명"`, 아니면 `"43%"`(위 예시의 `"20/20명"`은 분모가 20이라 실제로는 `"100%"`). 기능 사용률 `diff`의 빼기 기호는 U+2212(`−4명`)다.
- `summary.*.previous`: DAU·WAU·MAU는 한 주 전 같은 창의 값, `d7.previous`는 한 주 전 창의 비율(`pct`)이다. 그 창이 수집 시작(가장 이른 일간 요약 날짜)보다 앞이면 null이고 `trend`도 null이다. `trend`는 인원(분자) 차이 3명 기준.
- 리텐션 칸이 아직 다 지나지 않았으면 `active: 0`, `pct: null`, `level: null`, `display: "—"`.
- 퍼널 `steps[]`: `count`·`pct`·`display`는 이전 단계 대비가 아니라 **대상 가입자(`eligible`) 대비 도달률**이다(앞 단계를 건너뛰어도 인정하므로). 5단계 `HELD_AT_SETTLEMENT`만 분모가 7일 안에 정산된 경기가 있었던 사람이다. 단계 사이 전환율은 `pct`끼리 나눠 구하고, 가장 낮은 전환 구간은 서버가 `lowestStep`(그 구간의 뒤 단계 이름)으로 준다.
- 기능 사용률의 기능: `team_view`, `ranking_view`, `league_view`, `my_activity_view`, `page_view:{screen}`, `menu_click`, `invite_share`, `order_submit`, `season_share`, 그리고 `orders`에서 `buy`, `sell`.
- 작은 표본 규칙(인원 표시, 월 단위 합침, 숨김, 3명 미만 차이는 '비슷')은 서버가 적용해 `display`, `trend`로 내려 준다. 프런트는 그대로 그린다.
- `warning`: 버린 수나 거부 수가 받은 수의 1% 이상이거나, 05:00 KST가 지났는데 오늘 일간 요약이 끝나지 않음.

## 배치 (batch 서버)

| 시각(KST) | 작업 | 하는 일 |
| --- | --- | --- |
| 매일 03:30 | `WithdrawnUserPurgeJob`(있음) | 탈퇴자 삭제에 분석 데이터를 더한다: `tb_event_raw`(그 사용자의 `user_id` 행. 로그인 전 기록도 보낸 계정의 `user_id`로 저장되므로 함께 지워진다. 같은 `anon_id`라도 다른 계정이 보낸 행은 그 계정 것이라 남긴다), `tb_user_identity`, 일간 요약, 구단 조회 기록, 동의 기록. 계정 행이 없는 `user_id`의 분석 행(고아)도 지운다 |
| 매일 04:00 | `AnalyticsConsentPurgeJob` | 사용 통계 철회자(`state = OFF`)의 분석 데이터를 지운다. 끝나면 `tb_job_runs`에 완료 시각 |
| 매일 04:30 | `DailyActivitySummaryJob` | 어제·그제·사흘 전의 `tb_user_daily_activity`, `tb_user_team_daily`를 날짜마다 한 트랜잭션에서 지우고 다시 만든다. 그날 동의가 `ON`이었던 사용자만(동의를 다시 켠 날 이전은 만들지 않는다). 주문·리그 참여도 `has_server_activity`에 넣는다. `tb_job_runs` 잠금 행으로 동시에 돌지 않게 하고(잠금 시간 30분), 완료 시각을 남긴다 |
| 매일 04:50 | `AnalyticsRetentionJob` | `tb_event_raw`의 `received_at` 90일 지난 행을 1,000개씩 지운다. `tb_signup_funnel_daily`, `tb_analytics_ingest_daily`의 1년 지난 행을 지운다 |

## 프런트

- `lib/analytics/tracker`: 화면 코드는 `track(name, props)`만 부른다.
  - `anon_id`(UUID v7)는 localStorage. 로그아웃·탈퇴하면 새로 만든다.
  - 큐는 localStorage, 최대 500개(넘으면 오래된 것부터 버림). 10초마다 또는 20개가 차면 보낸다. `pagehide`·`visibilitychange(hidden)`에는 `fetch(…, { keepalive: true })`로 64KB 아래로 나눠 보낸다. 실패하면 간격을 늘려 같은 `eventId`로 다시 보낸다.
  - 로그인 여부 확인 전에는 큐에만 쌓고 `preLogin`을 표시한다. 로그인이 확인되고 동의가 `ON`이면 보내고, 로그아웃이 확인되면 큐를 버리고 그 뒤로는 쌓지 않는다. `OFF`면 큐를 비우고 멈춘다. 응답의 `consent: "OFF"`도 같다.
- 화면에 이벤트 붙이기: 위 사전의 `page_view`, `menu_click`, `invite_share`, `order_submit`, `season_share`. 구단 상세로 가는 링크에 `?from=list|ranking|home`.
- 가입 전 이탈: 로그인 화면의 카카오 버튼(`start`), 인증 취소·실패로 돌아왔을 때(`fail`). 로그인을 끝내면 localStorage에 표시를 남긴다.
- 화면: USR-02 `/my/activity`, USR-03 `/my/privacy`, USR-04 `/my/activity/card`(브라우저에서 PNG, Web Share API), ADM-01 `/admin/analytics`(PC, 차트는 shadcn Chart). MY-01의 '내 활동'·'개인정보 설정'을 연다. '알림 설정'은 '준비 중' 그대로.

## 완료 기준

- `docs/analytics-design.md` '테스트' 목록(k6 포함)과 USR-01~04, ADM-01, MKT-02의 '완료 기준'.
- 분석 저장에 DB 오류를 넣어도 조회 API는 200이고 주문은 커밋된다.
- 미동의 사용자를 더해도 ADM-01 숫자가 그대로다. 가짜 사용자 5명 고정 데이터로 퍼널·리텐션·D7이 손으로 구한 값과 같다.
- 철회·탈퇴 다음 날 그 사용자 행이 모든 분석 테이블에서 0개다.
