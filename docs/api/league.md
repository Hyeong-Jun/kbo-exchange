# 리그 API 계약 (3단계)

`docs/screens.md`의 핵심 규칙(리그·자금), LEG-01 ①·④, HOME-01 ①, USR-01 ④, `docs/analytics-design.md`(`league_members.invite_id`, `users.invited_by`)를 구현 수준으로 옮긴 것이다. 순위(LEG-01 ②·③)는 6단계라 여기 없다.

## 규칙

- 리그는 친구끼리 **2~20명**. 만든 사람이 리그장(OWNER). 한 사람이 여러 리그에 들어갈 수 있고, 같은 리그에 두 번 들어갈 수 없다.
- 리그에 들어갈 때 `tb_price_rules`에서 **그날(한국 날짜)에 유효한 `initial_cash`**(초안 1,000,000P)를 받는다. 자금은 리그마다 따로다. 충전·현금화 없음.
- 초대는 **초대 코드**로 한다. 리그 멤버가 '친구 초대'를 누를 때마다 초대 행이 하나 생기고(`tb_league_invites`), 링크는 `{APP_BASE_URL}/invite/{code}`다. '초대 코드로 참여'에 코드를 직접 넣어도 같은 코드다. 이 코드로 들어오면 `tb_league_members.invite_id`에 그 초대 행 ID를 남기고, 들어온 사람의 `tb_users.invited_by`가 비어 있으면 초대한 사람 ID를 넣는다(첫 초대만).
- 초대 코드는 만료되지 않지만 리그가 20명이면 참여를 거절한다. 리그장이 탈퇴하면 가장 오래된 멤버가 리그장이 되고, 혼자 남은 리그는 지운다(MY-01 ④. 탈퇴 배치는 6단계).
- 마지막으로 본 리그는 `tb_users.last_league_id`에 기억한다(HOME-01 ①).

## 엔드포인트

모두 로그인 필요. 오류는 `{ code, message }`.

| 메서드·경로 | 요청 | 응답 |
| --- | --- | --- |
| `POST /api/leagues` | `{ "name": "우리 동네 야구단" }` 이름 2~20자(앞뒤 공백 제거) | 201 `{ "leagueId": 1, "inviteCode": "A7K3PQ9D" }`. 만든 사람은 OWNER로 참여하고 자금을 받는다. 첫 초대 행도 함께 만들어 코드를 돌려준다 |
| `GET /api/leagues` | | 200 `{ "leagues": [{ "leagueId", "name", "memberCount", "myRole", "joinedAt" }], "lastLeagueId": 1 \| null }` 참여 중인 리그. 들어간 순서 |
| `GET /api/leagues/{leagueId}` | | 200 `{ "leagueId", "name", "memberCount", "maxMembers": 20, "myRole", "members": [{ "userId", "nickname", "role", "joinedAt" }] }`. 다른 사람의 보유·금액은 주지 않는다(LEG-01 ③). 멤버 아니면 403 |
| `POST /api/leagues/{leagueId}/invites` | | 201 `{ "inviteId": 12, "inviteCode": "A7K3PQ9D", "url": "https://…/invite/A7K3PQ9D" }`. 멤버만. 누를 때마다 새 행 |
| `GET /api/invites/{code}` | 로그인 없이도 가능 | 200 `{ "leagueName", "memberCount", "maxMembers": 20, "full": false, "inviterNickname": null \| "…", "alreadyMember": false }`. 없는 코드 404 `INVITE_NOT_FOUND` |
| `POST /api/invites/{code}/join` | | 201 `{ "leagueId": 1 }`. 가득 찼으면 409 `LEAGUE_FULL`, 이미 멤버면 409 `ALREADY_MEMBER`(leagueId 포함), 없는 코드 404 |
| `PUT /api/me/last-league` | `{ "leagueId": 1 }` | 204. 멤버가 아닌 리그면 403 |

- 로그인 안 한 사람이 `/invite/{code}`에 오면 프런트가 `/login?next=/invite/{code}`로 보내고, 가입(USR-01) 뒤 `next`로 돌아와 참여한다(USR-01 ④ "초대 링크로 왔으면 그 리그로"). `next`는 `GET /api/auth/kakao?next=…`가 세션에 기억하고 가입 응답의 `next`로 돌아온다.
- 초대 코드는 대문자·숫자 8자(혼동 글자 `0 O 1 I` 제외), 암호학적 난수. 유일 제약 충돌 시 재생성. 소문자로 넣어도 같은 코드로 본다. 코드 모양이 아닌 값(길이·글자가 다름)도 404 `INVITE_NOT_FOUND`로 답한다.

### 구현에서 확정한 세부

- **리그를 만들거나 참여하면 서버가 `tb_users.last_league_id`를 그 리그로 바꾼다.** 프런트가 바로 `PUT /api/me/last-league`를 또 불러도 무해하다.
- **정원 상한은 설정값** `app.league.max-members`(기본 20)이고, 리그를 만들 때 `tb_leagues.max_members`에 복사한다. 설정을 바꿔도 이미 있는 리그의 정원은 그대로다.
- **정원 경합**: 참여 트랜잭션은 리그 행을 `SELECT … FOR UPDATE`로 잠근 뒤 멤버 수를 세고 넣는다. 같은 리그에 동시에 들어오는 요청은 줄을 선다. 같은 사람의 중복 참여는 `UNIQUE(league_id, user_id)`가 마지막으로 막는다.
- `users.invited_by`는 첫 초대만 남기고, 자기 코드로 자기가 들어오는 경우(이미 멤버라 거절됨)는 남기지 않는다.
- 오류 코드(모두 `{ code, message }`, `ALREADY_MEMBER`만 `leagueId` 추가):

  | 상태 | code | 언제 |
  | --- | --- | --- |
  | 400 | `INVALID_LEAGUE_NAME` | 이름이 앞뒤 공백 제거 뒤 2~20자가 아님 |
  | 400 | `INVALID_REQUEST` | 본문이 없거나 필드가 빠짐(`name` 공백만, `leagueId` 없음) |
  | 401 | `UNAUTHORIZED` | 로그인 필요(초대 미리보기 제외) |
  | 403 | `NOT_LEAGUE_MEMBER` | 멤버가 아닌 리그 상세·초대 만들기·`last-league` |
  | 404 | `LEAGUE_NOT_FOUND` | 없는 리그 ID |
  | 404 | `INVITE_NOT_FOUND` | 없는 초대 코드 |
  | 409 | `LEAGUE_FULL` | 정원 도달 |
  | 409 | `ALREADY_MEMBER` | 이미 멤버. 본문에 `leagueId` |

- FK 정리 규칙: 리그를 지우면 멤버·초대는 CASCADE, 다른 사용자의 `last_league_id`는 SET NULL. 사용자를 지우면 그 사람의 멤버 행·초대 행은 CASCADE, 그가 만든 초대로 들어온 멤버의 `invite_id`는 SET NULL. `tb_leagues.owner_user_id`는 RESTRICT라 리그장을 지우기 전에 리그장을 넘기거나 리그를 지워야 한다(탈퇴 배치, 6단계).

## 테이블 (Flyway V3)

| 테이블 | 컬럼 | 비고 |
| --- | --- | --- |
| `tb_leagues` | `id` BIGINT PK AI, `name` VARCHAR(20) NOT NULL, `owner_user_id` BIGINT NOT NULL FK users, `max_members` INT NOT NULL DEFAULT 20, `created_at` DATETIME(6) NOT NULL | |
| `tb_league_members` | `id` BIGINT PK AI, `league_id` BIGINT NOT NULL FK, `user_id` BIGINT NOT NULL FK, `role` VARCHAR(10) NOT NULL (`OWNER`,`MEMBER`), `invite_id` BIGINT NULL FK invites, `initial_cash` BIGINT NOT NULL, `cash` BIGINT NOT NULL, `joined_at` DATETIME(6) NOT NULL, UNIQUE(league_id, user_id) | `cash`는 현재 현금. 4단계 주문이 바꾼다. `initial_cash`는 수익률 분모(HOME-01 ②) |
| `tb_league_invites` | `id` BIGINT PK AI, `league_id` BIGINT NOT NULL FK, `inviter_user_id` BIGINT NOT NULL FK users, `code` VARCHAR(8) NOT NULL UNIQUE, `created_at` DATETIME(6) NOT NULL | 공유 버튼을 누른 횟수 = 행 수. 분석의 `invite_share`와 잇는다 |
| `tb_users` 변경 | `last_league_id` BIGINT NULL 추가, FK leagues ON DELETE SET NULL | HOME-01 ① |

## 프런트 화면 (3단계 범위)

- `/leagues/new` 리그 만들기(이름 입력 → 생성 → 초대 링크 공유 안내 → 홈)
- `/leagues/join` 초대 코드 입력 → `GET /api/invites/{code}` 미리보기 → 참여
- `/invite/{code}` 초대 링크 랜딩. 미로그인이면 로그인으로(next 유지). 로그인 상태면 미리보기 + '참여하기'
- 리그 선택: 참여 리그가 없으면 홈 대신 '리그 만들기 · 초대 코드 입력'(HOME-01 ①). 리그 칩(여러 개일 때)과 `PUT /api/me/last-league`
- LEG-01의 순위 목록은 6단계. 3단계에서는 리그 탭에 리그 선택(①)과 친구 초대(④), 멤버 수, '혼자인 리그' 상태만 만든다.
- 친구 초대: `POST .../invites`로 코드를 받아 `navigator.share`(없으면 클립보드 복사). 브라우저 이벤트 `invite_share`는 7단계.
