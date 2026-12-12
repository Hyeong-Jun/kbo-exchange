# 자율 진행 중 보수적으로 정한 것 (사용자 검토 대기)

2026-12-10 사용자가 자리를 비운 동안 에이전트가 2·3·4·6단계를 진행하며 설계 문서에 없어 임시로 정한 항목이다. 사용자가 하나씩 확정하면 코드·문서를 같은 변경에서 고치고 이 파일에서 지운다.

## 1단계
- 메인 클래스를 루트 패키지(com.kboexchange)에 둠, batch에 webmvc 스타터 포함(actuator용), 탭 화면은 플레이스홀더, 상승/하락 색 값, innodb_buffer_pool_size 512M로 줄이기(관리자 창 필요)

## 2단계 백엔드
1. 퍼널 집계 코드가 analytics 모듈이 아니라 domain/analytics에 있음(SignupService가 호출). 7단계에서 이동 여부
2. 세션 만료 14일(spring.session.timeout)
3. 카카오 키 없으면 기본값 not-configured로 서버가 뜸. 기동 실패로 바꿀지
4. 탈퇴 회원 재로그인 → /login?error=withdrawn (삭제 배치 전 재가입 불가)
5. 필수 동의 3개를 tb_user_agreements 3행으로, termsVersion 하나로 기록
6. nickname NULL(닉네임 화면이 설계에 없음)
7. tb_login_logs.user_id FK 없음
8. /api/signup permitAll, 세션 없으면 401 SIGNUP_SESSION_MISSING
9. ClockConfig(UTC Clock)를 domain에
10. 약관 버전 "2026-12-01" 임시값
11. tb_spring_session_ATTRIBUTES 는 대문자 포함(Spring Session이 이름을 고정. CLAUDE.md 소문자 규칙 예외)
12. GET /api/me 는 설계에 없는 보조 API

## 2단계 프런트
1. 카카오 로고 없음(색·문구만)
2. 공개 경로에 /, /signup/*, /terms, /privacy
3. 문서 페이지 '뒤로'는 /signup/consent 고정(USR-03에서 열면 history.back로 바꿔야)
4. 이용약관 본문 9개 조를 새로 씀(설계에 없음). 사용자 검토 필요. [운영자명], [문의 이메일] 빈칸
5. DocTable 모바일 가로 스크롤(5열)

## 3단계 프런트
1. /invite/{code}는 비공개 경로(비로그인은 /login?next=)
2. 공유 문구 "'{리그이름}' 리그에 초대해요. 같이 구단을 사고팔며 수익률로 겨뤄요." 제목 "KBO 구단 거래소"
3. 리그 생성·참여 직후 프런트가 PUT /api/me/last-league 호출
4. 리그 선택은 네이티브 select 칩(shadcn Select 미추가)
5. 리그 탭 멤버 목록은 닉네임만, NULL이면 "멤버 {userId}"
6. 혼자인 리그 판단 memberCount <= 1
7. 리그 만들기 '뒤로'·'홈으로'는 /home 고정

## 계약 문서에서 내가 정한 것
- auth: 세션 쿠키 SESSION, 로그인 기록 purge 04:10 KST, Redirect URI {APP_BASE_URL}/api/auth/callback/kakao
- league: 정원 2~20, 초대 코드 8자 행 단위, invited_by 첫 초대만, tb_users.last_league_id
- market: 팀 코드 10개, 시가 10,000P(game_id NULL), avg_buy_price 버림, season_year 컬럼(seasons 테이블 대신), expectedPrice 선택, 거래 마감 규칙(오늘 경기 하나라도 시작 AND 미정산·미취소 경기 존재)

## 사용자가 할 일
- VS Code 재시작 후 폴더 kbo-exchange → kbo-exchange-backend (프런트 CLAUDE.md/README 경로, Claude 메모리 폴더 복사)
- 카카오 개발자 앱 생성, KAKAO_CLIENT_ID / KAKAO_CLIENT_SECRET / APP_BASE_URL 환경 변수
- pnpm exec playwright install chromium
- innodb_buffer_pool_size 512M (관리자 PowerShell)
- 운영자 지정 `UPDATE tb_users SET role='ADMIN' WHERE id=?`, 웹훅 환경 변수 OPS_ALERT_WEBHOOK_URL(디스코드는 주소 끝 /slack), 시즌마다 개막일 SQL(README '로컬 실행' 4)

## 5단계 결정 (2026-12-10)
- 확정, 문서 반영: 기준가 1P 미만 반올림(HALF_UP). 시즌은 정규시즌 개막~한국시리즈, 시범경기 미반영, 1월 1일 초기화. 배당 밸런스는 시즌 시뮬레이터로 확인(batch 테스트 도구). 시즌 상태 계산은 5단계 백엔드에서 settlement.md 정의대로 고쳤다.
- 2026-12-12 확정: 배당은 경기 전 기준가 기준, 운영자는 tb_users.role, 순위 스냅샷은 그날 마지막 정산 직후, 정산 지연 알림은 디스코드·슬랙 웹훅. 계약은 docs/api/settlement.md.
- 2026-12-12 확정: 경기 결과 출처는 API-Sports(시즌 중 유료, 어댑터는 다음 작업). 정규시즌 개막일은 운영자가 시즌마다 tb_seasons.opening_date에 넣는다. (KBO 홈페이지·네이버는 robots.txt·약관이 자동 수집 금지, The Odds API는 결과 없음, TheSportsDB 무료 키는 취소 경기 누락)


## 3단계 백엔드
1. 리그 생성·참여 시 서버가 last_league_id 자동 갱신(프런트 PUT과 중복, 무해)
2. 정원 상한 app.league.max-members(yml) → tb_leagues.max_members 복사. 테이블로 옮길지
3. 리그 이름 400 INVALID_LEAGUE_NAME, 공백만은 INVALID_REQUEST
4. 코드 모양이 아닌 입력도 404 INVITE_NOT_FOUND
5. tb_leagues.owner_user_id RESTRICT → 탈퇴 시 리그장 이전·삭제가 먼저
6. 초대 코드 유일 충돌 재시도 5회, 넘으면 500

## 4단계 프런트
1. MKT-02 경로 /teams/{teamId}(설계서대로)
2. 리그 없을 때 MKT-01은 가격만 + 리그 만들기 안내, MKT-02는 NoLeague
3. 목록 행 '0.0% 무승부' 표시 생략(lastResult 없음)
4. 시트 기본 수량 1주(프로토타입 10주), '절반'은 최대의 절반
5. 거절 뒤 재시도는 새 clientOrderId, 네트워크 오류만 같은 id
6. 최근 경기 '더 보기'는 10개 안에서만
7. 추이 그래프 SVG, 경기일 등간격
8. 경기 카드에 구장 없음
9. 마지막 경기 문구는 날짜형
10. 정렬 기억 키 kbo-exchange.market-sort
11. expectedPrice 항상 전송

## 6단계 계약(home.md)에서 내가 정한 것
- 순위 스냅샷 없으면 LIVE 계산, 동률은 joinedAt 오름차순
- 탈퇴 즉시: withdrawn_at, invited_by 비움, 리그장 이전/혼자면 리그 삭제, 세션 삭제. 배치 03:30 KST 삭제
- 마이 메뉴(내 활동·알림·개인정보 설정)는 '준비 중' 비활성(7단계)
- LEG-01 경로 /leagues/{leagueId}, /league는 redirect


## 6단계 프런트
1. 오늘 경기 칩: BEFORE_FIRST인데 첫 경기 시각 지나면 '경기 중 · 정산 대기', 서버 시각 모르면 '거래 마감 HH:MM'
2. 개막 전 카드: 총자산 카드를 안내 카드로 대체 + 시작 자금 한 줄
3. 순위 화면이 경로의 리그를 last-league로 자동 기억(PUT)
4. 리그 칩 바꾸면 PUT + /leagues/{id} push
5. MY-01 메뉴: '공지 · 문의' 제외, '리그 관리' → /league, '나가기' 없음
6. 탈퇴 문구 '탈퇴하고 모두 지우기', 확인 화면 본문은 MY-01 ④ 요약(법률 검토 전)
7. 닉네임 없으면 '나', 아바타 첫 글자
8. 순위 403/404 모두 '참여하지 않은 리그예요'
9. 탈퇴 뒤 이동 먼저, 캐시 비우기 뒤(RequireLogin 401 경쟁 방지)


## 4단계 백엔드
1. 개막가 10,000P 10행을 V4가 seed(price_date 2026-01-01, season_year 2026). 실제 개막일·시즌 결정 뒤 5단계에서 재검토
2. 정산 지연 허용 30분, 최근 경기 10일을 yml app.market.* 설정으로
3. 마감 판정은 시각 기준(starts_at <= now면 SCHEDULED라도 마감)
4. SUSPENDED 미정산 경기는 날짜 무관 마감(IN_GAME)
5. GET /api/teams에 멤버 아닌 leagueId → 403
6. INVALID_QTY(0 이하)는 400이 아니라 거절 행 저장
7. recentGames 끝 날짜: 오늘 경기 모두 정산·취소면 오늘, 아니면 어제
8. todayGame 모두 끝났으면 마지막 경기 반환
9. lastGame.score는 내 구단 점수 앞('3:5'), 없으면 빈 문자열
10. returnPct HALF_UP 둘째 자리, 평균 매수가 내림
11. 다른 사용자의 clientOrderId 재사용 → 409 CLIENT_ORDER_ID_CONFLICT
12. 기준가 없는 구단 주문 → 409 PRICE_NOT_AVAILABLE
13. double_header_no TINYINT → 엔티티 byte

## 6단계 백엔드
1. todayGames.state에 DONE 추가(계약 변경, 프런트 반영 완료)
2. SETTLED 순위에서 스냅샷 뒤 들어온 멤버는 0.00%로 뒤에 붙이고 재번호
3. memberCount가 홈·순위는 탈퇴자 제외, 3단계 리그 목록·상세는 전체 행 수
5. 떠나는 리그장의 멤버 행은 남기고 역할만 MEMBER로(다음 날 삭제)
6. 삭제 배치 03:30 KST, 사용자별 트랜잭션, 리그장이면 건너뛰고 warn
7. 탈퇴 재요청 멱등 204, withdrawn_at은 처음 시각 유지
8. tb_rank_snapshots.user_id 인덱스 추가
9. LIVE 순위 마지막 정렬 키 userId

## 5단계 백엔드 (계약 docs/api/settlement.md '이 계약에서 내가 정한 것' 밖에서 정한 것)
1. 수동 정산 API는 더블헤더 순서를 따지지 않는다. 순서는 배치만 지킨다(운영자가 2차전을 먼저 넣으면 그대로 정산)
2. 수동 입력은 FINAL·CANCELED만 받고 그 밖의 상태는 400 INVALID_SCORE. 이미 취소된(미정산) 경기도 FINAL로 고쳐 정산할 수 있다(출처가 취소로 잘못 준 경우)
3. 취소(수집기·수동)도 GameCanceled 이벤트로 그날 스냅샷을 찍는다(취소로 그날이 끝나는 경우). 이벤트 처리가 실패하면 5분 배치가 어제·오늘 중 스냅샷이 없는 날만 채운다
4. 지금 시즌 = 가격 행의 가장 큰 season_year. 정산 가격 행의 season_year는 경기 전 기준가 행을 잇는다
5. 개막가 행(game_id NULL)의 등락은 0(지난 시즌 마지막 값과 비교하지 않음). 마지막 경기(lastGame)는 지금 시즌 경기만, 최근 경기 목록은 날짜로만 자른다
6. 홈 lastSettlement는 '올해 가장 최근 정산일'(오늘 정산이 있으면 오늘)의 내 내역 합계. 한국시리즈 승수에서 무승부는 세지 않는다
7. 운영자 확인을 보안 설정(요청마다 DB)과 서비스 양쪽에서 한다. 탈퇴한 ADMIN은 운영자가 아니다. 감사 IP는 request.getRemoteAddr()(프록시 뒤 X-Forwarded-For는 배포 환경이 정해지면)
8. 감사 기록 detail은 바꾸기 전·후의 상태·점수·final_at JSON
9. 배당 입금은 원자적 UPDATE 대신 잠근 멤버 행 엔티티 갱신(같은 잠금 아래라 결과는 같다)
10. 시즌 초기화는 탈퇴 대기(삭제 배치 전) 멤버도 포함해 모든 멤버의 cash·initial_cash를 바꾼다
11. 수집기 출처 호출이 실패하면 WARN 로그만(운영자 알림 없음)
12. 웹훅 연결 제한 5초, 읽기 제한 10초. RestClient는 자동 설정 빈 대신 컴포넌트가 직접 만든다
13. batch 테스트 프로필은 스케줄링을 끈다(app.scheduling.enabled=false). 테스트가 작업 메서드를 직접 부른다
14. tb_games 에 출처가 준 더블헤더 순번이 바뀌어도 고치지 않는다(고칠 메서드 없음)
