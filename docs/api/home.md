# 6단계 API 계약: 홈, 리그 순위, 마이(탈퇴)

화면 설계서 HOME-01, LEG-01, MY-01의 '(제안)' 경로를 확정한 것. 프런트와 백엔드가 같은 파일을 본다.

## 의존 관계와 범위

- 총자산 = 현금 + Σ(보유 수량 × 기준가). 기준가는 `tb_team_prices` 최신 행(4단계). 정산 전에는 모두 개막가라 수익률은 0%다.
- 순위 기준은 '마지막 정산 기준 시즌 수익률'(핵심 규칙). 정산 배치(5단계)가 정산 뒤 `tb_rank_snapshots`에 그날 순위를 쓴다. **5단계 전까지는 스냅샷이 없으므로** 순위 API는 스냅샷이 없을 때 지금 값으로 계산해 돌려준다(`basis: "LIVE"`). 스냅샷이 생기면 그 값을 쓴다(`basis: "SETTLED"`). 6단계 백엔드는 두 경로를 다 만들되 스냅샷을 쓰는 코드는 5단계가 채운다.
- '어제 정산'(HOME-01 ⑤), '지난주 대비 순위 변화'(LEG-01 ③)는 정산 기록이 필요하다. 6단계에서는 응답 필드를 두고 **null** 로 돌려주며, 프런트는 null이면 그 줄을 숨긴다. 5단계가 채운다.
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
    "state": "BEFORE_FIRST" | "IN_PROGRESS" | "SETTLING" | "NO_GAME",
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
- `todayGames.state`: 오늘(KST) 경기가 없으면 `NO_GAME`, 모두 시작 전이면 `BEFORE_FIRST`, 하나라도 시작했고 미정산·미취소 경기가 있으면 `IN_PROGRESS`(경기 중) 또는 `SETTLING`(모두 FINAL인데 미정산), 취소 경기는 세지 않는다. 판정은 4단계 `TradingHaltService`와 같은 규칙을 쓴다.
- `seasonState`, `daysToOpening`: 시즌 구분은 아직 정하지 않았다(CLAUDE.md '아직 정하지 않은 것'). 6단계에서는 `tb_games`에 올해(KST) 경기가 하나도 없으면 `PRE_SEASON`과 `daysToOpening: null`, 있으면 `IN_SEASON`으로 둔다. `OFF_SEASON`은 5단계 시즌 결정 뒤에 쓴다. **결정 필요**.
- `lastSettlement`는 6단계에서 항상 null. 5단계가 `tb_settlements`(정산 기록)를 만들면 채운다.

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
| `tb_rank_snapshots` | `id` BIGINT PK AI, `league_id` BIGINT FK CASCADE, `user_id` BIGINT FK CASCADE, `league_member_id` BIGINT FK CASCADE, `kst_date` DATE, `total_assets` BIGINT, `return_pct` DECIMAL(8,2), `rank_no` INT, `created_at` DATETIME(6) | UNIQUE(league_id, user_id, kst_date). 분석 설계가 요구하는 '일간 수익률·순위 스냅샷'. **6단계는 테이블만 만들고 쓰지 않는다. 5단계 정산 배치가 정산 뒤 리그마다 쓴다.** 조회는 `(league_id, kst_date)` 인덱스 |

`tb_users.withdrawn_at`은 2단계 V2에 이미 있다.

## 프런트 화면

- `/home` HOME-01: 리그 칩(3단계 `HomeLeagueHeader` 재사용), 총자산 카드(누르면 `/leagues/{leagueId}`), 오늘 경기(내 구단 굵게, 칩: 가장 이른 경기까지 남은 시간 / 정산 대기 / 오늘 경기 없음 · 종일 거래 가능), 내 보유(평가액 순, 행 → `/teams/{teamId}`, 없으면 '아직 산 구단이 없어요 · 시세 보기'), 어제 정산(null이면 숨김), 개막 전이면 총자산 카드 자리에 '개막까지 N일'(`daysToOpening` null이면 '개막 전 · 미리 사 둘 수 있어요').
- `/leagues/{leagueId}` LEG-01: 3단계 `/league` 탭 화면을 이 경로로 옮기고 순위 목록을 붙인다. 하단 탭 '리그'는 현재 리그의 `/leagues/{leagueId}`로 간다. 순위 기준 날짜(`asOf`, LIVE면 '지금 기준'), 내 행 강조, 순위 변화(null이면 숨김), 초대 버튼(3단계 `InviteShare`).
- `/my` MY-01: 메뉴 목록(내 활동·알림 설정·개인정보 설정은 7단계라 비활성 표시 '준비 중'), 로그아웃(2단계), 탈퇴하기 → `/my/withdraw` 확인 화면(지워지는 것·남는 것 설명, 처리방침 링크, 확인 버튼) → `POST /api/me/withdraw` → `/login?withdrawn=1`에서 '탈퇴했어요' 안내.
- 로딩은 카드별 스켈레톤, 실패하면 화면 전체 '불러오지 못했어요 · 다시 시도'.
