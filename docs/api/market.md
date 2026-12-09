# 구단·기준가·주문 API 계약 (4단계)

`docs/screens.md`의 핵심 규칙(종목·가격·주문·거래 마감), MKT-01, MKT-02 ①~⑥, ORD-01을 구현 수준으로 옮긴 것이다. 정산(가격 계산, 배당, 지연)은 5단계라 여기서는 **저장된 값을 읽고, 거래 마감을 판정하고, 주문을 체결**하는 것까지만 다룬다.

## 아직 정하지 않은 것과 4단계의 처리

| 미정 항목 | 4단계 처리 |
| --- | --- |
| 경기 일정·결과 출처 | `tb_games`를 만들고 컬럼만 정한다. 채우는 것은 5단계(수집 어댑터 또는 관리자 입력). 4단계 테스트는 직접 넣은 경기로 한다 |
| 시즌 구분·자금 초기화 | 테이블은 두지 않고 `season_year` INT 컬럼만 둔다. 개막가 10,000P 행은 5단계 '시즌 시작' 작업이 넣는다. 4단계 테스트는 직접 넣는다 |
| 기준가 반올림 | 4단계는 저장된 정수 P를 읽기만 한다. 평균 매수가는 정수 P로 **내림**(결정 필요) |

## 규칙 (구현 기준)

- 구단은 KBO 10개. `tb_teams`에 seed. 구단 이름은 공개된 구단명을 쓰고 로고 등 자산은 넣지 않는다.
- 기준가는 `tb_team_prices`의 **그 구단 가장 최근 행**이다. API와 화면은 계산하지 않는다. 개막가는 10,000P(경기 없는 행, `game_id` NULL).
- **거래 마감**: 그 구단의 오늘(한국 날짜) 경기 중 `starts_at <= now`인 경기가 하나라도 있고, 오늘 경기 중 정산되지 않은 경기(`settled_at IS NULL AND status <> 'CANCELED'`)가 하나라도 있으면 마감. 더블헤더는 첫 경기 시작부터 둘째 경기 정산까지 이어진다. 서스펜디드(`SUSPENDED`)는 재개 경기가 정산될 때까지 마감이 이어지므로, 재개 경기는 같은 `game_id`의 `starts_at`·`game_date`를 재개일로 갱신하는 것으로 처리한다(5단계에서 확정). 취소(`CANCELED`)가 확정되면 바로 연다.
- **주문**: 지금 기준가로 즉시 체결, 1주 단위, 수수료 없음. 서버가 마감·기준가·잔액(매수)·보유 수량(매도)을 다시 검사하고 한 트랜잭션에서 `tb_league_members.cash`와 `tb_holdings`를 바꾼다. 같은 `clientOrderId`는 두 번째도 첫 응답과 같은 결과를 돌려준다(저장된 주문 행으로 응답). 거절도 `tb_orders`에 `REJECTED`와 이유를 남긴다.
- 동시 주문: 같은 리그 멤버의 주문은 `tb_league_members` 행을 `SELECT ... FOR UPDATE`로 잠근 뒤 처리한다. 잔고가 두 번 쓰이지 않음을 테스트로 증명한다.
- 서버 시각: 화면 타이머용으로 응답에 `serverTime`(UTC ISO)을 넣는다.

## 엔드포인트

모두 로그인 필요. 오류는 `{ code, message }`.

| 메서드·경로 | 요청 | 응답 |
| --- | --- | --- |
| `GET /api/teams?leagueId=` | `leagueId` 선택. 주면 내 보유 수량을 함께 | 200 `{ "serverTime", "priceAsOf": "2026-04-05"(마지막 정산 경기일) \| null, "teams": [{ "teamId", "code", "name", "shortName", "price", "changePct", "changeAmount", "todayGame": { "gameId", "startsAt", "opponentShortName", "isHome", "status" } \| null, "tradingHalted": true/false, "haltReason": "IN_GAME" \| "SETTLING" \| "SETTLEMENT_DELAYED" \| null, "myQty": 3 \| null }] }`. 등락은 직전 행 대비. `SETTLEMENT_DELAYED`는 경기 종료 추정 시각 + 30분이 지나도 미정산일 때(종료 시각 기록이 5단계에 생기면 그 값, 지금은 `status='FINAL'`인데 `settled_at` NULL이면서 `final_at + 30분 < now`) |
| `GET /api/teams/{teamId}?leagueId=` | `leagueId` 필수(내 보유·평가) | 200 `{ "serverTime", "team": {…MKT-01 행과 같음}, "lastGame": { "gameDate", "opponentShortName", "result": "WIN"\|"LOSS"\|"DRAW"\|"CANCELED", "score": "5:3", "changePct" } \| null, "series": [{ "gameDate", "price" }] 개막가부터 경기일별, "recentGames": [{ "gameDate", "gameId" \| null, "opponentShortName" \| null, "result" \| null, "changePct" \| null, "dividendPerShare" \| null }] 최근 10개 날짜(경기 없는 날 포함, 배당은 5단계 전까지 null), "holding": { "qty", "avgBuyPrice", "valuation", "returnPct" } \| null(0주), "cash": 123456 }`. 컨트롤러에 `@TrackUsage("team_view")` 자리(7단계에 구현, 지금은 주석) |
| `POST /api/orders` | `{ "leagueId", "teamId", "side": "BUY"\|"SELL", "qty", "clientOrderId": UUID, "expectedPrice": 10200 (선택) }` | 201 `{ "orderId", "clientOrderId", "status": "FILLED", "side", "qty", "price", "amount", "cashAfter", "qtyAfter" }` 또는 200 `{ "orderId", "clientOrderId", "status": "REJECTED", "reason": "TRADING_CLOSED"\|"INSUFFICIENT_CASH"\|"INSUFFICIENT_QTY"\|"PRICE_CHANGED"\|"INVALID_QTY", "message": "한국어" , "price": 현재 기준가 }`. 리그 멤버가 아니면 403. 같은 `clientOrderId` 재요청은 저장된 결과를 같은 상태 코드로 |

- `expectedPrice`는 ORD-01 거절 이유 '기준가 바뀜'을 위한 것이다. 시트를 열 때 본 기준가를 보내고, 다르면 `PRICE_CHANGED`로 거절한다. 설계 요청 본문에는 없어 선택으로 둔다(결정 필요).

## 테이블 (Flyway V4)

| 테이블 | 컬럼 | 비고 |
| --- | --- | --- |
| `tb_teams` | `id` BIGINT PK, `code` VARCHAR(3) UNIQUE, `name` VARCHAR(20), `short_name` VARCHAR(10), `sort_order` INT | seed 10행. code: LG, OB, SSG, KT, SS, NC, LT, HH, KIA, WO. 이름은 LG 트윈스, 두산 베어스, SSG 랜더스, kt wiz, 삼성 라이온즈, NC 다이노스, 롯데 자이언츠, 한화 이글스, KIA 타이거즈, 키움 히어로즈 |
| `tb_games` | `id` BIGINT PK AI, `season_year` INT, `game_date` DATE(한국 날짜), `starts_at` DATETIME(6) UTC, `home_team_id`, `away_team_id`, `double_header_no` TINYINT DEFAULT 0, `status` VARCHAR(12) (`SCHEDULED`,`IN_PROGRESS`,`FINAL`,`CANCELED`,`SUSPENDED`), `home_score` INT NULL, `away_score` INT NULL, `final_at` DATETIME(6) NULL(종료 확정 시각), `settled_at` DATETIME(6) NULL, `source` VARCHAR(20) NULL, `source_game_id` VARCHAR(50) NULL, `created_at`, `updated_at` | 인덱스 (game_date), (home_team_id, game_date), (away_team_id, game_date). (source, source_game_id) 유일 |
| `tb_team_prices` | `id` BIGINT PK AI, `team_id` FK, `season_year` INT, `price_date` DATE(경기일, 한국), `game_id` BIGINT NULL FK, `price` BIGINT, `change_pct` DECIMAL(6,2), `created_at` | UNIQUE(team_id, game_id) — 개막가는 game_id NULL이라 유일 제약에서 빠지므로 (team_id, season_year, price_date, COALESCE 대신) 개막가 중복은 애플리케이션이 막는다. 인덱스 (team_id, created_at) |
| `tb_holdings` | `id` BIGINT PK AI, `league_member_id` FK, `team_id` FK, `qty` INT, `avg_buy_price` BIGINT, `updated_at` | UNIQUE(league_member_id, team_id). qty 0이 되면 행을 지운다 |
| `tb_orders` | `id` BIGINT PK AI, `client_order_id` CHAR(36), `league_id` FK, `user_id` FK, `league_member_id` FK, `team_id` FK, `side` VARCHAR(4), `qty` INT, `price` BIGINT(요청 시점 기준가), `amount` BIGINT, `status` VARCHAR(8) (`FILLED`,`REJECTED`), `reject_reason` VARCHAR(20) NULL, `cash_after` BIGINT NULL, `qty_after` INT NULL, `created_at` | UNIQUE(client_order_id). 거절도 저장(분석의 퍼널·거절률) |

## 프런트 화면 (4단계 범위)

- `/market` MKT-01: 정렬 3종(기기에 기억: localStorage), 구단 행(54px 이상), 경기 시작 시각이 지나면 타이머로 '경기 중 · 거래 정지'로 바뀜(serverTime 기준), 정산 지연 띠.
- `/teams/{teamId}` MKT-02: 가격·등락, 시즌 추이 선 그래프(개막가 점선), 오늘 경기와 마감 카운트다운(1분 단위), 최근 경기 목록(더 보기), 내 보유, 매수·매도 버튼(마감 중·0주 비활성).
- ORD-01 시트: 수량 입력(+10, 절반, 최대), 금액 요약, 마감 안내(열어 둔 채 시각이 지나면 잠김), `clientOrderId`는 시트를 열 때 생성, 요청 중 잠금, 거절 이유 표시, 성공 토스트 'LG 10주 샀어요'와 보유 갱신(TanStack Query invalidate).
- 색: 오르면 `text-up`(빨강), 내리면 `text-down`(파랑).
