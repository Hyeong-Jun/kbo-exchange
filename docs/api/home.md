# 6단계 API 계약: 홈, 리그 순위, 마이(탈퇴)

화면 설계서 HOME-01, LEG-01, MY-01의 '(제안)' 경로를 확정한 것. 프런트와 백엔드가 같은 파일을 본다.

## 의존 관계와 범위

- 총자산 = 현금 + Σ(보유 수량 × 기준가). 기준가는 `tb_team_prices` 최신 행(4단계). 정산 전에는 모두 개막가라 수익률은 0%다.
- 순위 기준은 '마지막 정산 기준 시즌 수익률'(핵심 규칙). 정산 배치(5단계)가 그날 경기가 모두 정산·취소되면 `tb_rank_snapshots`에 그날 순위를 쓴다(`docs/api/settlement.md` '순위 스냅샷'). 순위 API는 올해(KST) 스냅샷이 있으면 그 값(`basis: "SETTLED"`), 없으면 지금 값으로 계산해 돌려준다(`basis: "LIVE"`).
- '어제 정산'(HOME-01 ⑤), '지난주 대비 순위 변화'(LEG-01 ③)는 5단계 정산 기록(`tb_member_settlements`, `tb_rank_snapshots`)으로 채운다. 기록이 없으면 **null** 이고, 프런트는 null이면 그 줄을 숨긴다.
- 탈퇴(MY-01 ④)는 즉시 `tb_users.withdrawn_at`을 찍고 세션을 끝낸다. 실제 삭제는 batch가 다음 날 한다.

## 엔드포인트

| 경로 | 요청 | 응답 |
| --- | --- | --- |
| `GET /api/home?leagueId=` | `leagueId` 필수. 멤버가 아니면 403 `NOT_LEAGUE_MEMBER` | 200 아래 '홈 응답' |
| `GET /api/leagues/{leagueId}/ranking` | 멤버만(403 `NOT_LEAGUE_MEMBER`). 컨트롤러에 `@TrackUsage("ranking_view")` 자리(7단계, 지금은 주석) | 200 아래 '순위 응답' |
| `POST /api/me/withdraw` | 본문 없음. CSRF 헤더 필요 | 204. `withdrawn_at` 기록, 세션 무효화, `SESSION` 쿠키 삭제. 이미 탈퇴면 204 |

로그아웃은 2단계 `POST /api/auth/logout`, 리그 목록·선택은 3단계 `GET /api/leagues`, `PUT /api/me/last-league`를 그대로 쓴다.

### 홈 응답

```json
{
  "serverTime": "2026-04-06T02:10:00Z",
  "league": { "leagueId": 1, "name": "우리 동네 야구단", "memberCount": 5 },
  "assets": {
    "cash": 412000,
    "holdingsValue": 603400,
    "totalAssets": 1015400,
    "initialCash": 1000000,
    "returnPct": 1.54,
    "rank": 2,
    "rankBasis": "LIVE" | "SETTLED",
    "rankAsOf": "2026-04-05" | null
  },
  "todayGames": {
    "kstDate": "2026-04-06",
    "state": "BEFORE_FIRST" | "IN_PROGRESS" | "SETTLING" | "DONE" | "NO_GAME",
    "firstStartsAt": "2026-04-06T09:30:00Z" | null,
    "games": [
      { "gameId": 10, "startsAt": "2026-04-06T09:30:00Z", "homeTeamId": 1, "homeShortName": "LG", "awayTeamId": 2, "awayShortName": "두산", "status": "SCHEDULED", "iHoldHome": true, "iHoldAway": false }
    ]
  },
  "holdings": [
    { "teamId": 1, "shortName": "LG", "qty": 30, "price": 10200, "valuation": 306000, "changePct": 2.0, "changeAmount": 200 }
  ],
  "lastSettlement": null | {
    "kstDate": "2026-04-05",
    "priceChange": 6000,
    "dividend": 1530,
    "total": 7530,
    "state": "DONE" | "IN_PROGRESS" | "DELAYED"
  },
  "seasonState": "PRE_SEASON" | "IN_SEASON" | "OFF_SEASON",
  "daysToOpening": 12 | null
}
```

- `returnPct` = (`totalAssets` ÷ `initialCash` − 1) × 100, 소수 둘째 자리 반올림. `initialCash`는 `tb_league_members.initial_cash`.
- `rank`는 순위 API와 같은 계산(아래). 홈 카드와 LEG-01 순위가 항상 같아야 한다(LEG-01 완료 기준).
- `holdings`는 평가액 큰 순서. `changePct`, `changeAmount`는 4단계 `GET /api/teams` 행과 같은 값(직전 기준가 대비).
- `todayGames.state`: 오늘(KST) 경기가 없으면 `NO_GAME`, 모두 시작 전이면 `BEFORE_FIRST`, 하나라도 시작했고 미정산·미취소 경기가 있으면 `IN_PROGRESS`(경기 중) 또는 `SETTLING`(모두 FINAL인데 미정산), 모두 정산됐으면 `DONE`. 취소 경기는 세지 않는다. 판정은 4단계 `TradingHaltService`와 같은 규칙을 쓴다. 자세한 순서는 아래 '구현에서 확정한 세부'.
- `seasonState`, `daysToOpening`: 시즌 구분은 2026-12-10에 정했다(CLAUDE.md 도메인 규칙). 1월 1일(KST)부터 정규시즌 첫 경기 전까지 `PRE_SEASON`, 정규시즌 개막부터 한국시리즈 마지막 경기 정산까지 `IN_SEASON`, 그 뒤 12월 31일까지 `OFF_SEASON`. 판정은 저장된 경기로 한다: 올해 정규시즌(`game_type = REGULAR`) 경기 중 시작한 것이 없으면 `PRE_SEASON`, 올해 정산된 한국시리즈 경기에서 4승한 구단이 있으면 `OFF_SEASON`, 그 밖에는 `IN_SEASON`. `daysToOpening`은 `PRE_SEASON`이고 올해 `tb_seasons.opening_date`(운영자가 넣는 정규시즌 개막일)가 오늘 뒤일 때만 그날까지 남은 날, 그 밖에는 null(`docs/api/settlement.md` '시즌 상태').
- `lastSettlement`: 올해 `tb_settlements`의 가장 최근 `kst_date`에 대한 내 `tb_member_settlements` 합계. 올해 정산이 없으면 null. 자세한 규칙은 `docs/api/settlement.md` '읽기 쪽 바뀌는 것'.

### 순위 응답

```json
{
  "serverTime": "2026-04-06T02:10:00Z",
  "league": { "leagueId": 1, "name": "우리 동네 야구단", "memberCount": 5, "maxMembers": 20 },
  "basis": "LIVE" | "SETTLED",
  "asOf": "2026-04-05" | null,
  "myUserId": 7,
  "rows": [
    { "rank": 1, "userId": 3, "nickname": "야구광", "returnPct": 3.21, "rankChange": null | 2, "joinedAt": "2026-03-20T01:00:00Z" }
  ]
}
```

- 다른 사람의 현금·보유·총자산은 주지 않는다(LEG-01 ③). `returnPct`만 준다.
- 정렬: `returnPct` 내림차순. 동률이면 **먼저 들어온 사람(`joinedAt` 오름차순)** 이 위. 설계의 '그 수익률에 먼저 도달한 사람'은 도달 시각 기록이 없어 6단계에서는 이렇게 둔다. **결정 필요**(5단계 스냅샷에 도달 시각을 두면 바꿀 수 있다).
- `rankChange`는 지난주(7일 전 스냅샷) 대비 순위 변화(양수가 상승). 스냅샷이 없으면 null.
- 탈퇴한 멤버(`tb_users.withdrawn_at` NOT NULL)는 즉시 순위에서 빠진다(MY-01 ④). `memberCount`에서도 뺀다.
- 혼자인 리그(`memberCount <= 1`)도 `rows`에 자기 한 줄을 준다. 화면은 목록 대신 초대 안내를 보여 준다.
- 닉네임이 NULL이면 null로 준다(2단계 결정: 닉네임 화면이 아직 없다). 화면은 `멤버 {userId}`로 대신 표시한다.

### 탈퇴 처리

**즉시(POST /api/me/withdraw, 한 트랜잭션)**

1. `tb_users.withdrawn_at = now`.
2. 다른 사람의 `tb_users.invited_by`가 이 사람이면 NULL로.
3. 리그장인 리그마다: 탈퇴하지 않은 다른 멤버가 있으면 가장 오래된 멤버(`joined_at` 오름차순)에게 `owner_user_id`를 넘기고 그 멤버 `role`을 OWNER로. 다른 멤버가 없으면 리그를 지운다(`tb_leagues` 삭제 → FK CASCADE로 초대·멤버·보유·주문도 삭제).
4. 세션 무효화(`tb_spring_session`에서 이 사용자의 세션 모두 삭제), `SESSION` 쿠키 삭제.
5. 로그인 기록은 남긴다.

**다음 날 배치(batch, 매일 03:30 KST, `WithdrawnUserPurgeJob`)**

- `withdrawn_at < 오늘 KST 00:00`인 사용자마다, 한 트랜잭션에서: `tb_orders`, `tb_holdings`, `tb_league_members`, `tb_rank_snapshots`(있으면), `tb_league_invites`(이 사람이 만든 것. 이미 쓴 `league_members.invite_id`는 FK SET NULL), `tb_analytics_consent`, `tb_user_agreements`, 분석 테이블(7단계에서 추가), 마지막으로 `tb_users` 행을 지운다.
- 이 사람이 OWNER인 리그는 즉시 단계에서 이미 넘겼으므로 배치에서는 `tb_leagues.owner_user_id` RESTRICT에 걸리지 않는다. 걸리면 그 사용자만 건너뛰고 경고 로그를 남긴다(다음 날 다시 시도).
- `tb_login_logs`는 건드리지 않는다(2단계 purge가 3개월 뒤 지운다).
- 시각 03:30은 로그인 기록 purge(04:10)와 겹치지 않게 둔 것. **결정 필요**.

**탈퇴한 사람의 재로그인**: 2단계 결정대로 삭제 배치 전에는 `/login?error=withdrawn`. 배치 뒤에는 새 회원으로 가입한다(핵심 규칙 '같은 카카오 계정으로 다시 가입하면 처음부터').

## 테이블 (Flyway V5)

| 테이블 | 컬럼 | 비고 |
| --- | --- | --- |
| `tb_rank_snapshots` | `id` BIGINT PK AI, `league_id` BIGINT FK CASCADE, `user_id` BIGINT FK CASCADE, `league_member_id` BIGINT FK CASCADE, `kst_date` DATE, `total_assets` BIGINT, `return_pct` DECIMAL(8,2), `rank_no` INT, `created_at` DATETIME(6) | UNIQUE(league_id, user_id, kst_date). 분석 설계가 요구하는 '일간 수익률·순위 스냅샷'. **5단계 정산 배치가 그날 경기가 다 끝나면 리그마다 쓰고, 수동 정산 뒤 다시 쓴다.** 조회는 `(league_id, kst_date)` 인덱스 |

`tb_users.withdrawn_at`은 2단계 V2에 이미 있다.

## 구현에서 확정한 세부 (백엔드 6단계)

- **`todayGames.state`에 `DONE` 추가**: 오늘 경기가 모두 정산(또는 취소)된 뒤의 상태. 위 4개만으로는 '정산 끝, 다시 거래 가능'을 나타낼 수 없었다. 프런트 zod enum 에 `DONE`을 더하고 칩 문구(예: '오늘 정산 끝 · 거래 가능')를 정해야 한다. 판정 순서: 취소 아닌 경기가 없으면 `NO_GAME` → 하나도 시작 전이면 `BEFORE_FIRST` → 미정산 경기가 없으면 `DONE` → 미정산 중 FINAL 이 아닌 것이 있으면 `IN_PROGRESS`, 모두 FINAL 이면 `SETTLING`. 시작 여부는 거래 마감과 같이 `starts_at <= now`로 본다(상태가 SCHEDULED 라도).
- `todayGames.games`에는 취소 경기도 들어간다(화면이 '취소'로 표시). `firstStartsAt`은 취소 아닌 경기 중 가장 이른 시작 시각.
- `holdings`는 수량 0 행을 빼고 평가액 내림차순(같으면 teamId 오름차순)으로 서버가 정렬한다.
- `league.memberCount`(홈·순위 모두)는 탈퇴하지 않은 멤버 수. `GET /api/leagues`의 memberCount 는 3단계 그대로 전체 행 수라 탈퇴자가 지워지는 다음 날까지 둘이 다를 수 있다(결정 필요: 3단계 쪽도 맞출지).
- 순위 **SETTLED** 경로: 스냅샷의 `rank_no` 순서를 유지하되, 스냅샷 뒤 탈퇴한 사람은 빼고, 스냅샷 뒤 들어온 멤버는 뒤에 `0.00%`로 붙인 뒤(기준가는 정산 때만 바뀌므로 정확히 0) 1부터 다시 번호를 매긴다. `rankChange`는 `asOf − 7일` 스냅샷이 있을 때만 `지난 순위 − 지금 순위`.
- 순위 **LIVE** 경로의 정렬 키: `returnPct` 내림차순 → `joinedAt` 오름차순 → `userId` 오름차순.
- `assets.returnPct`는 항상 지금 값(LIVE 식)이고, `assets.rank`/`rankBasis`/`rankAsOf`는 순위 API와 같은 계산이다. 정산 직후 스냅샷 수익률과 지금 수익률은 같다.
- 오류 코드: 없는 리그 404 `LEAGUE_NOT_FOUND`, 멤버 아님 403 `NOT_LEAGUE_MEMBER`, `leagueId` 없음 400 `INVALID_REQUEST`(3·4단계와 같은 핸들러).
- **세션 삭제 방법**: `AuthenticatedUser`가 `AuthenticatedPrincipal`을 구현해 `getName()`이 사용자 ID 문자열을 돌려주고, Spring Session 이 그 값을 `tb_spring_session.PRINCIPAL_NAME`에 적는다. 탈퇴 때 `FindByIndexNameSessionRepository.findByPrincipalName(userId)`로 모든 기기의 세션을 지운다. 순서는 DB 탈퇴 → 지금 요청 세션 무효화(응답에 SESSION 쿠키 삭제) → 나머지 세션 삭제.
- 탈퇴 즉시 단계에서 떠나는 사람의 멤버 행은 남고(다음 날 배치가 지운다) 역할만 `MEMBER`로 바뀐다. 넘겨받는 사람은 탈퇴하지 않은 멤버 중 `joined_at`이 가장 빠른 사람. 혼자 남은 리그를 지울 때 그 리그가 `last_league_id`였으면 함께 비운다.
- 삭제 배치는 사용자마다 트랜잭션 하나(`TransactionTemplate`). 아직 리그장이면 그 사람만 건너뛰고 경고 로그. 삭제 순서: 주문 → 보유 → 스냅샷 → 멤버 → 이 사람이 만든 초대 → 사용 통계 동의 → 약관 동의 → 다른 사람의 `invited_by` 비움 → 사용자 행. `tb_users` FK CASCADE 로도 지워지지만 무엇을 지우는지 코드에 남긴다.
- 테이블 `tb_rank_snapshots`에 `user_id` 인덱스를 더했다(삭제 배치용).

## 프런트 화면

- `/home` HOME-01: 리그 칩(3단계 `HomeLeagueHeader` 재사용), 총자산 카드(누르면 `/leagues/{leagueId}`), 오늘 경기(내 구단 굵게, 칩: 가장 이른 경기까지 남은 시간 / 정산 대기 / 오늘 경기 없음 · 종일 거래 가능), 내 보유(평가액 순, 행 → `/teams/{teamId}`, 없으면 '아직 산 구단이 없어요 · 시세 보기'), 어제 정산(null이면 숨김), 개막 전이면 총자산 카드 자리에 '개막까지 N일'(`daysToOpening` null이면 '개막 전 · 미리 사 둘 수 있어요').
- `/leagues/{leagueId}` LEG-01: 3단계 `/league` 탭 화면을 이 경로로 옮기고 순위 목록을 붙인다. 하단 탭 '리그'는 현재 리그의 `/leagues/{leagueId}`로 간다. 순위 기준 날짜(`asOf`, LIVE면 '지금 기준'), 내 행 강조, 순위 변화(null이면 숨김), 초대 버튼(3단계 `InviteShare`).
- `/my` MY-01: 메뉴 목록(내 활동·알림 설정·개인정보 설정은 7단계라 비활성 표시 '준비 중'), 로그아웃(2단계), 탈퇴하기 → `/my/withdraw` 확인 화면(지워지는 것·남는 것 설명, 처리방침 링크, 확인 버튼) → `POST /api/me/withdraw` → `/login?withdrawn=1`에서 '탈퇴했어요' 안내.
- 로딩은 카드별 스켈레톤, 실패하면 화면 전체 '불러오지 못했어요 · 다시 시도'.
