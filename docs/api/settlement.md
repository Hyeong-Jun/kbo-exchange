# 5단계 계약: 정산 배치

`docs/screens.md`의 핵심 규칙(가격·배당·정산·시즌)과 MKT-02 '가격 규칙', '정산과 지연'을 구현 수준으로 옮긴 것이다. 경기 결과를 받아 기준가와 배당을 계산해 저장하고, 정산 지연을 알리고, 운영자가 결과를 직접 넣을 수 있게 하고, 순위 스냅샷과 1월 1일 시즌 초기화를 한다. 화면은 4·6단계에서 이미 이 값을 받도록 만들어 두었으므로 프런트는 바뀌지 않는다.

## 사용자가 정한 것 (2026-12-10, 12-12)

| 항목 | 결정 |
| --- | --- |
| 기준가 반올림 | 1P 미만 반올림(HALF_UP). 배당은 1P 미만 버림 |
| 시즌 | 정규시즌 개막 ~ 한국시리즈 끝. 시범경기는 가격·배당에 반영하지 않는다. 12월 31일까지 최종 순위 유지, 1월 1일(KST) 자금·기준가 초기화 |
| 배당 기준 가격 | 경기 전 기준가. 10,000P 구단이 이겨 10,200P가 되면 주당 50P |
| 운영자 권한 | `tb_users.role`(USER/ADMIN). 관리자 지정은 DB에서 직접 |
| 순위 스냅샷 시점 | 그날 경기가 모두 정산·취소된 직후. 03:00 전 수동 정산이 있으면 그 뒤 다시 찍는다 |
| 정산 지연 알림 | 디스코드·슬랙 웹훅 |
| 배당 밸런스 | 시즌 시뮬레이터를 batch 모듈 테스트 도구로 만든다(화면 없음) |
| 경기 결과 출처 | API-Sports(시즌 중 유료). 어댑터는 다음 작업에서 넣는다. 이번 단계는 포트, 기본 `none` 어댑터, 테스트용 가짜 출처까지 |
| 정규시즌 개막일 | 운영자가 시즌마다 DB(`tb_seasons.opening_date`)에 넣는다. 수집기는 이 날 앞선 경기를 시범경기로 본다(API-Sports가 시범경기를 가려 주지 않는다) |

## 테이블 (V6)

| 테이블 | 바뀌는 것 |
| --- | --- |
| `tb_users` | `role` VARCHAR(10) NOT NULL DEFAULT 'USER'. 값 USER, ADMIN |
| `tb_games` | `game_type` VARCHAR(12) NOT NULL DEFAULT 'REGULAR'(REGULAR, POSTSEASON. 시범경기는 저장하지 않는다), `postseason_round` VARCHAR(16) NULL(WILDCARD, SEMI_PLAYOFF, PLAYOFF, KOREAN_SERIES) |
| `tb_settlements` (새) | 경기 하나의 정산 기록. `id`, `game_id` UNIQUE FK, `kst_date`(정산한 경기의 `game_date`), `price_rule_id` FK, `winner_team_id` NULL(무승부), `home_change_pct`·`away_change_pct` DECIMAL(5,2)(부호 있음), `home_price_before`·`home_price_after`·`away_price_before`·`away_price_after` BIGINT, `dividend_per_share` BIGINT(무승부 0), `source` VARCHAR(20)(COLLECTOR, ADMIN), `settled_by_user_id` BIGINT NULL(FK 없음. 수동 정산한 운영자), `created_at` |
| `tb_member_settlements` (새) | 멤버별 정산 내역. 두 구단 중 하나라도 들고 있던 멤버마다, 구단마다 한 행. `id`, `settlement_id` FK CASCADE, `league_id`, `league_member_id` FK CASCADE, `user_id` FK CASCADE, `team_id`, `qty`, `price_before`, `price_after`, `price_change_amount`(= qty × (after − before)), `dividend_per_share`, `dividend_amount`(= qty × dividend_per_share. 진 구단·무승부는 0), `created_at`. UNIQUE(settlement_id, league_member_id, team_id), 인덱스 (league_member_id, created_at) |
| `tb_ops_alerts` (새) | 운영자 알림. `id`, `alert_type` VARCHAR(30)(SETTLEMENT_DELAYED, SEASON_OPENING_MISSING), `dedup_key` VARCHAR(100) NOT NULL UNIQUE(예: `SETTLEMENT_DELAYED:123`, `SEASON_OPENING_MISSING:2027`), `game_id` NULL FK, `message` VARCHAR(500), `channel` VARCHAR(10)(WEBHOOK, LOG), `sent_at` NULL, `attempts` INT, `last_error` VARCHAR(300) NULL, `created_at`. `dedup_key` 유일 제약이 '같은 알림은 1번만'을 지킨다(경기와 상관없는 알림은 `game_id`가 NULL이라 (종류, 경기) 유일 제약으로는 못 막는다) |
| `tb_admin_audit_logs` (새) | 운영자 작업 감사 기록. `id`, `admin_user_id` BIGINT(FK 없음), `action` VARCHAR(50)(GAME_RESULT_INPUT), `target_type`, `target_id`, `detail` VARCHAR(1000)(바꾸기 전·후 JSON 문자열), `ip` VARCHAR(45), `created_at`. 탈퇴해도 지우지 않는다(ADM-01 접속 기록과 같은 근거) |
| `tb_seasons` (새) | 시즌. `season_year` INT PK, `opening_date` DATE NULL(정규시즌 개막일 KST. 운영자가 SQL로 넣는다), `reset_at` DATETIME(6) NULL(1월 1일 초기화 시각), `reset_member_count` INT NULL, `created_at`, `updated_at`. V6에서 2026 행을 넣는다(`reset_at` 채움: 2026 개막가는 V4가 넣었다. `opening_date` NULL) |

## 가격과 배당 계산

규칙은 경기일(`game_date`)에 유효한 `tb_price_rules` 행(`effective_from` ≤ 경기일 중 가장 최근)을 쓴다.

- 이긴 구단 변동률 = min(`max_change_pct`, `win_change_pct` + max(0, 점수 차 − `margin_threshold_runs` + 1) × `margin_step_pct`). 진 구단은 같은 크기로 음수, 무승부는 두 구단 0.
  - 초안 값으로: 1점 차 2.0%, 2점 차 2.3%, 3점 차 2.6%, … 7점 차 3.8%, 8점 차부터 4.0%.
- 새 기준가 = 경기 전 기준가 × (1 + 변동률 ÷ 100), 1P 미만 HALF_UP. 예: 12,480P 승리 2% → 12,729.6 → 12,730P, 패배 −2% → 12,230.4 → 12,230P.
- `tb_team_prices`에 두 구단 각각 한 행(`price_date` = 경기일, `game_id`, `change_pct` = 규칙 변동률). 무승부도 0% 행을 넣는다(경기별 기록에 보이도록). 취소는 행이 없다.
- 주당 배당 = floor(이긴 구단의 경기 전 기준가 × `dividend_pct` ÷ 100). 예: 12,480P × 0.5% = 62.4 → 62P. 멤버 배당 = 보유 수량 × 주당 배당. 화면의 '주당 배당'(MKT-02 `dividendPerShare`, 정수)과 받은 배당이 항상 맞도록 주당에서 버린다(screens.md '주당 기준가의 0.5%(1P 미만 버림)'를 그렇게 읽었다).
- 수치는 `PriceChangeCalculator`(domain `settlement/domain`, 스프링·DB 없는 순수 클래스) 한 곳에서 계산한다. 정산 배치와 시뮬레이터가 같은 클래스를 쓴다.

## 정산 흐름

DDD는 여기서만 제대로 쓴다. 애그리거트는 경기 하나의 정산(`GameSettlement`)이고, 가격 행·멤버 정산 내역·배당 입금·`settled_at`은 한 트랜잭션이다. 커밋 뒤 `GameSettled`(gameId, kstDate) 이벤트로 순위 스냅샷을 처리한다. 푸시는 발송 방법이 정해지면 같은 이벤트에 붙인다.

1. 대상: `status = FINAL`, `settled_at IS NULL`, 두 점수가 있음. `final_at`, `id` 순서로 처리한다.
2. 순서 보장: 같은 구단에 `final_at`이 더 이른 미정산 FINAL 경기가 있으면 이번 경기는 건너뛴다(더블헤더 1차전이 지연되면 2차전도 기다린다).
3. 검사: 점수가 없거나 음수거나, 홈·원정이 같으면 정산하지 않고 WARN 로그만 남긴다(구단 매핑이 없는 경기는 수집기가 저장하지 않는다). 그러면 지연 → 운영자 수동 정산으로 넘어간다. 출처 오류로 틀린 값을 정산하는 것보다 늦는 쪽을 택한다(정산 정정 절차는 설계에 없다).
4. 트랜잭션: 경기 행 `SELECT … FOR UPDATE` → `settled_at` 다시 확인(이미 정산이면 끝) → 두 구단 보유 행 전부(모든 리그) 읽기 → 그 멤버 행 잠금(ID 순) → 두 구단 행 잠금(ID 순) → 규칙 → 두 구단 경기 전 기준가(가장 최근 가격 행을 잠금 읽기) → 새 기준가·가격 행 → 멤버 정산 내역 → 이긴 구단 보유자 현금 입금 → `tb_settlements` → `settled_at = now`.
    - 잠금 순서는 주문·시즌 초기화와 같게 멤버 → 구단이다. 주문은 멤버를 잠근 뒤 주문 행(거절 포함)을 넣고, 구단 FK 확인이 구단 행에 공유 잠금을 건다. 정산이 구단을 먼저 잠그면 교착이 난다(테스트로 재현했다).
    - 경기 전 기준가는 잠금 읽기로 최신 커밋 값을 읽는다. MariaDB 기본 격리 수준(REPEATABLE READ)에서는 수동 정산처럼 트랜잭션 앞부분에서 다른 것을 먼저 읽으면 그 시점 스냅샷이 남아, 그사이 커밋된 같은 구단 앞 경기(더블헤더 1차전)의 새 기준가를 못 보고 옛 가격에서 다시 계산한다(테스트로 재현했다).
5. 커밋 뒤 `GameSettled`: 그 경기일(`kstDate`)의 경기가 SUSPENDED를 빼고 모두 정산되었거나 CANCELED면 모든 리그의 순위 스냅샷을 그 날짜로 다시 쓴다(아래).

배치 주기: 수집 + 정산 5분마다(screens.md '배치는 5분마다'). 지연 알림 확인 1분마다.

## 경기 결과 수집 포트

헥사고날 포트·어댑터는 여기와 웹 푸시 두 곳에만 쓴다(CLAUDE.md).

- 포트 `GameResultSource.fetch(LocalDate fromKst, LocalDate toKst) → List<SourceGame>`. `SourceGame`: `sourceGameId`, `gameType`(EXHIBITION, REGULAR, POSTSEASON), `postseasonRound`, `homeTeamCode`, `awayTeamCode`(`tb_teams.code`), `doubleHeaderNo`, `startsAt`(Instant), `status`(SCHEDULED, IN_PROGRESS, FINAL, CANCELED, SUSPENDED), `homeScore`, `awayScore`.
- 수집기(`GameCollector`): 5분마다 어제·오늘(KST), 매일 06:00 KST에 오늘부터 60일 일정을 받아 `(source, source_game_id)`로 넣거나 고친다. 경기 하나가 트랜잭션 하나이고 경기 행을 잠그고 고친다(수동 입력·정산과 겹치지 않게).
  - 시범경기는 저장하지 않는다: 출처가 EXHIBITION으로 주거나, 그 시즌 `tb_seasons.opening_date`보다 앞선 경기(KST 경기일). 출처가 REGULAR라고 줘도 마찬가지다. 와일드카드는 출처가 REGULAR로 줘도 가격 규칙이 같아 괜찮다.
  - 그 시즌의 `opening_date`가 없으면 그 시즌 경기는 하나도 저장하지 않고 운영자 알림 `SEASON_OPENING_MISSING`을 시즌마다 1번 보낸다(문구에 개막일을 넣는 SQL).
  - `tb_teams.code`로 매핑되지 않는 구단이 있는 경기(올스타전 등)는 저장하지 않고 INFO 로그만 남긴다.
  - 정산된 경기는 고치지 않는다. 출처 값이 정산 값과 다르면 WARN 로그.
  - `final_at`은 FINAL을 처음 본 시각(UTC).
  - 서스펜디드 보호: 시작한 적이 있는 경기(`IN_PROGRESS`·`SUSPENDED`로 저장됐거나 점수가 있음)가 FINAL·CANCELED가 아닌 채로 출처에서 다른 날(KST)로 옮겨지거나 출처 상태가 SUSPENDED면 `status = SUSPENDED`로 두고 `game_date`·`starts_at`만 재개 일정으로 바꾼다. 중단 시점 점수는 지우지 않고, 출처가 재개 일정을 예정(SCHEDULED)으로 줘도 예정으로 되돌리지 않는다. 날짜가 미뤄진 순간 거래가 열려 중단 시점 점수를 보고 사는 일을 막는다(거래 마감은 미정산 SUSPENDED를 날짜와 상관없이 막는다).
  - 한 번도 시작하지 않은 경기의 날짜 변경은 일반 일정 변경이다. 시작했던 경기가 출처에서 CANCELED(노게임)로 오면 CANCELED다.
- 어댑터: 설정 `app.collector.source`. 기본 `none`(빈 목록, 시작할 때 INFO 한 번). API-Sports 어댑터는 다음 작업에서 넣는다. 테스트는 테스트 소스의 가짜 어댑터(`fake`)를 쓴다.

## 정산 지연 알림

- 1분마다: FINAL, 미정산, `final_at + app.market.settlement-delay-allowance(30분) < now`, 그 경기의 알림 행(`dedup_key = SETTLEMENT_DELAYED:{gameId}`)이 없음 → 행을 넣는다. 그다음 아직 못 보낸 알림(수집기가 만든 개막일 없음 알림 포함)을 보낸다. `dedup_key` 유일 제약이 '1번만'을 지킨다.
- 웹훅: 설정 `app.ops-alert.webhook-url`(환경 변수 `OPS_ALERT_WEBHOOK_URL`, 비밀값이라 저장소에 넣지 않는다). 본문 `{"text": "…"}`(슬랙 형식). 디스코드는 웹훅 주소 끝에 `/slack`을 붙이면 같은 본문을 받는다.
- 주소가 비어 있으면 WARN 로그만 남기고 `channel = LOG`, `sent_at = now`.
- 보내기 실패하면 `sent_at` NULL, `attempts`·`last_error`를 남기고 다음 확인에서 다시 보낸다(최대 3번). `last_error`와 로그에는 예외 종류와 HTTP 상태만 남긴다(예외 메시지에 비밀값인 웹훅 주소가 섞일 수 있다).
- 문구 예: `[정산 지연] 2026-04-05 LG vs 두산(경기 123) 종료 18:40 KST, 35분째 미정산. 다음 날 03:00까지 확정되지 않으면 수동 정산: POST /api/admin/games/123/result`. 개인정보는 넣지 않는다.
- 웹훅은 포트로 만들지 않는다(포트는 두 곳만). batch의 평범한 컴포넌트로 두고 README '구조 결정'에 이유를 적는다.

## 수동 정산 API (api 서버)

`POST /api/admin/games/{gameId}/result`. CSRF 필요.

- 권한: 로그인 + `tb_users.role = ADMIN`. 역할은 요청마다 DB에서 읽는다(세션에 넣지 않아 권한을 빼면 바로 막힌다). 미로그인 401, 관리자가 아니면 403 `{"code": "FORBIDDEN"}`.
- 요청: `{ "status": "FINAL" | "CANCELED", "homeScore": 5, "awayScore": 3 }`. CANCELED면 점수를 받지 않는다.
- 동작: 한 트랜잭션에서 경기 행 잠금 → 상태·점수 저장(`final_at`이 없으면 now) → FINAL이면 위 정산 흐름 4를 그대로 실행(`source = ADMIN`, `settled_by_user_id`) → 감사 기록(바꾸기 전·후, IP).
- 응답 200: `{ "gameId", "status", "settled": true | false(취소), "homePrice", "awayPrice", "dividendPerShare" }`(취소면 가격·배당 null).
- 오류: 404 `GAME_NOT_FOUND`, 409 `ALREADY_SETTLED`(이미 정산), 409 `GAME_NOT_STARTED`(`starts_at > now`), 400 `INVALID_SCORE`(음수, FINAL인데 점수 없음).
- 수집기와 동시에 정산하려 하면 경기 행 잠금으로 한쪽만 정산되고, 늦은 쪽은 409(API) 또는 건너뜀(배치)이 된다.

## 순위 스냅샷

- `GameSettled` 뒤 그날 경기가 다 끝났으면(정산 흐름 5) 리그마다 지금 값으로 순위를 계산해 `tb_rank_snapshots`에 `(league_id, user_id, kst_date)`로 넣거나 덮어쓴다. 계산은 6단계 LIVE 순위와 같은 코드(`RankingService`)를 쓴다. 탈퇴한 멤버는 넣지 않는다.
- 스냅샷 읽기(순위 API SETTLED, 홈 `rank`, `rankChange`)는 **올해(KST) 스냅샷만** 쓴다. 1월 1일 초기화 뒤 지난 시즌 스냅샷이 새 시즌 순위로 보이지 않게 하기 위해서다. 올해 스냅샷이 없으면 LIVE.

## 1월 1일 시즌 초기화

- batch가 매시 5분(KST)에 확인한다: 올해(KST)의 `tb_seasons` 행을 잠그고(없으면 만든다) `reset_at`이 비어 있으면 실행한다. 서버가 자정에 꺼져 있었어도 켜지면 따라잡는다. 운영자가 개막일을 넣으려고 행을 먼저 만들어 두었어도 `reset_at`이 비어 있으면 실행한다.
- 한 트랜잭션: 구단마다 개막가 행(`season_year` = 올해, `price_date` = 1월 1일, `game_id` NULL, 가격 = 설정 `app.season.opening-price` 기본 10,000, `change_pct` 0) → `tb_holdings` 전부 삭제 → 모든 멤버의 `cash`와 `initial_cash`를 1월 1일에 유효한 규칙의 `initial_cash`로 → `tb_seasons.reset_at`, `reset_member_count`.
- 주문, 정산 기록, 순위 스냅샷은 지우지 않는다(지난 시즌 기록과 결산 카드에 쓴다).
- 가격 조회(시세 등락, 시즌 추이, 최근 경기)는 올해 시즌 행만 쓴다. 추이는 올해 개막가부터 그린다.

## 시즌 상태 (home.md `seasonState`를 이 정의로 바꾼다)

- 올해(KST) REGULAR 경기 중 `starts_at ≤ now`인 것이 없으면 `PRE_SEASON`.
- 올해 정산된 KOREAN_SERIES 경기에서 4승한 구단이 있으면 `OFF_SEASON`.
- 그 밖에는 `IN_SEASON`.
- `daysToOpening`: `PRE_SEASON`이고 올해 `tb_seasons.opening_date`가 있고 오늘 뒤면 그날까지 남은 날, 아니면 null.

## 읽기 쪽 바뀌는 것

- 홈 `lastSettlement`: 올해 `tb_settlements`의 가장 최근 `kst_date`. 그날 내 `tb_member_settlements` 합계로 `priceChange`, `dividend`, `total`(들고 있던 게 없으면 0). `state`는 그날 경기 중 지연(SETTLEMENT_DELAYED와 같은 판정)이 있으면 `DELAYED`, 미정산·미취소·비서스펜디드가 있으면 `IN_PROGRESS`, 아니면 `DONE`. 올해 정산이 없으면 null.
- 시세 상세 `recentGames[].dividendPerShare`: 정산된 경기면 이 구단이 이겼을 때 `tb_settlements.dividend_per_share`, 지거나 비기면 0, 미정산·취소면 null.
- 탈퇴 다음 날 삭제에 `tb_member_settlements`를 더한다(배당은 거래 기록이다). `tb_settlements`, `tb_admin_audit_logs`, `tb_ops_alerts`에는 개인 기록이 없다.

## 시즌 시뮬레이터

batch 모듈 테스트 소스에 둔다. 스프링·DB 없이 `PriceChangeCalculator`를 그대로 쓴다. 실행: `.\gradlew.bat :batch:simulateSeason`(인자로 시즌 수, 시드, 규칙 값).

- 한 시즌: 10개 구단, 구단당 144경기. 구단 실력은 시즌마다 뽑는다(승률 평균 .500, 표준편차 약 .06). 점수 차 분포와 무승부 비율은 KBO와 비슷하게 잡고 가정을 보고서에 적는다.
- 전략(각 1,000,000P, 1주 단위, 수수료 없음): 현금만, 10개 균등 보유, 가장 강한 구단 몰빵(실력을 안다고 가정), 무작위 한 구단 몰빵, 최근 10경기 승률 상위 3구단으로 주마다 갈아타기.
- 출력: 전략별 시즌 수익률 평균·중앙값·10%·90%, 리그 1위를 차지한 비율, 수익 중 배당 비중, 5할 구단의 시즌 가격 변화. 배당률 0.5%, 0.3%, 0.2%, 0.1%로 같은 표를 만든다. 시드를 고정해 결과가 매번 같다. 표는 `batch/build/simulation/report.md`에 쓴다.

## 완료 기준

- 계산 단위 테스트: 위 예시 값(점수 차별 변동률, 상한, HALF_UP 두 예, 주당 배당 62P와 10주 620P).
- 정산 통합 테스트: 가격 행, 멤버 정산 내역, 배당 입금, `settled_at`, 거래 정지 해제. 더블헤더 순서, 서스펜디드(재개 경기 정산 전까지 정지), 취소(바로 재개), 같은 경기 두 번 정산 안 됨, 수동 API와 배치 동시 정산 시 한쪽만.
- 경기 종료 31분 뒤 지연 알림이 웹훅으로 1번만 간다(모의 서버로 확인).
- 수집기: 개막일 전 경기는 저장하지 않고, 개막일이 없으면 저장하지 않고 알림을 1번 보내며, 개막일이 있으면 저장한다. 구단 매핑이 없는 경기는 저장하지 않는다. 서스펜디드 보호(날짜가 미뤄져도 SUSPENDED로 거래 정지, 시작 안 한 경기는 일정 변경, 노게임은 CANCELED).
- 그날 마지막 경기 정산 뒤 스냅샷이 생기고, 수동 정산 뒤 덮어쓴다.
- 시즌 초기화를 두 번 돌려도 한 번만 바뀐다. 초기화 뒤 순위는 LIVE, 시세 추이는 새 개막가부터.
- 수동 정산 API: 401, 403(USER), 200(ADMIN)과 감사 기록, 409.
- 탈퇴 삭제 배치가 멤버 정산 내역을 지운다.
- ArchUnit 규칙 통과, 전체 테스트 통과. 시뮬레이터가 보고서를 만든다.

## 이 계약에서 내가 정한 것 (검토 필요)

- 주당 배당에서 1P 미만을 버린다(멤버 합계에서 한 번 버리는 방식이 아님).
- 무승부도 0% 가격 행을 넣는다.
- 출처 값이 이상하면 정산하지 않고 지연으로 넘긴다. 정산 뒤 출처 값이 바뀌어도 고치지 않고 로그만 남긴다.
- 개막가 10,000P를 설정 `app.season.opening-price`에 둔다(정원·지연 허용 시간처럼 yml. 규칙 테이블로 옮길지는 decisions-pending).
- 개막일이 없는 시즌은 경기를 하나도 저장하지 않는다(시범경기를 정규시즌으로 잘못 정산하는 것보다 늦는 쪽). 알림은 출처가 EXHIBITION이 아닌 경기를 줬을 때만 만든다.
- 서스펜디드 보호에서 '시작한 적이 있음'을 저장된 상태(IN_PROGRESS·SUSPENDED·FINAL)나 점수로 본다. 수집 주기(5분) 사이에 시작하고 바로 중단·연기된 경기는 출처가 SUSPENDED를 줄 때만 지킨다.
- 출처가 준 홈·원정 구단이 저장된 경기와 다르면 고치지 않고 WARN 로그만 남긴다.
- 정산 지연 알림의 '분째'는 알림 행을 만든 시각 기준이다(재시도해도 문구는 그대로).
- 시즌 종료 판정을 한국시리즈 4승으로 한다. 그래서 수집기가 포스트시즌 라운드를 채워야 한다.
- 웹훅을 포트가 아닌 평범한 컴포넌트로 둔다.
