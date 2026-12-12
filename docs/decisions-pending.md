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
11. 수집기 출처 호출이 실패하면 WARN 로그만(운영자 알림 없음). 경기 미종료 알림(GAME_UNFINISHED, 시작 6시간 뒤)이 출처 장애도 잡는다
12. 웹훅 연결 제한 5초, 읽기 제한 10초. RestClient는 자동 설정 빈 대신 컴포넌트가 직접 만든다
13. batch 테스트 프로필은 스케줄링을 끈다(app.scheduling.enabled=false). 테스트가 작업 메서드를 직접 부른다
14. tb_games 에 출처가 준 더블헤더 순번이 바뀌어도 고치지 않는다(고칠 메서드 없음)

## 5단계 어댑터·시뮬레이터
1. 경기 미종료 알림의 '시간째'는 알림 행을 만든 시각 기준(재시도해도 문구 그대로). 경기마다 1번이라 서스펜디드 재개 뒤 다시 6시간이 지나도 또 보내지 않는다
2. app.ops-alert.unfinished-after 는 yml 설정(기본 6h, 0 이하면 기동 실패). tb_ops_alerts.alert_type 컬럼 주석(V6)에는 GAME_UNFINISHED 가 없다(주석만이라 V7 을 만들지 않음)
3. API-Sports 키가 비어 있으면 어댑터 생성자에서 IllegalStateException 으로 기동 실패. 연결 제한 5초, 읽기 제한 20초. RestClient 는 어댑터가 직접 만든다
4. API-Sports 실패 예외(ApiSportsException)에는 원인 예외를 붙이지 않는다(키 노출 방지). 사유는 HTTP 상태, 예외 종류, 키를 **** 로 가린 errors 문구(300자까지)이고 어댑터가 WARN 으로도 남긴다(수집기는 예외 종류만 남기므로)
5. 응답 경기에 id·시작 시각·구단 ID 가 없으면 WARN 후 건너뛴다. timestamp 가 없으면 date(ISO, 오프셋 포함)를 읽는다. 숫자가 문자열로 와도 읽는다
6. week 가 빈 문자열이면 null 처럼 정규시즌. 모르는 week(예: 와일드카드가 어떤 값으로 오는지 모른다)는 라운드 없는 POSTSEASON
7. 더블헤더 판정의 두 구단은 홈·원정 순서 없이 본다. 시작 시각이 같으면 id 순. 3경기 이상이면 1, 2, 3. 어댑터는 경기를 시작 시각 순으로 돌려준다
8. 남은 호출 헤더가 숫자가 아니면 무시한다
9. 우천 연기 재개(CANCELED → 새 날짜 SCHEDULED)는 수집기가 이미 지원해 코드를 고치지 않고 테스트만 더했다. 다시 열린 경기의 더블헤더 순번은 처음 값을 유지한다(5단계 백엔드 14번과 같음)
10. 시뮬레이터 모형: 홈 이점 없음, 실력 .300~.700 으로 자름, 진 팀 점수 0~5 균등, 무승부 점수 0~6, 6점 이상 21%를 6점 7%·7점 5%·8점 3.5%·9점 2.5%·10점 3%로 나눔
11. MOMENTUM_TOP3: 첫 7일은 10개 균등, 7·14·…일째 정산 뒤 갈아탄다. 무승부는 0.5승, 동률이면 시즌 승률 → 구단 번호. 갈아탈 때 판 돈만 쓰고 배당은 쓰지 않는다
12. EQUAL_HOLD_REINVEST: 7일마다 현금 ÷ 10 씩 주 단위로 산 뒤 남은 현금으로 평가액이 가장 작은 구단부터 1주씩 산다
13. 리그 1위 비율에서 총자산이 같으면 나눠 센다. 5할 구단은 무승부를 뺀 승률 .490 이상 .510 이하
14. 보고서에 승률 구간별 가격 변화·배당 표를 더했다(설계 출력 목록 밖). 기본 시드 20261212

## 5단계 검증 뒤 보완 (2026-12-12)
1. API-Sports POST(연기)는 점수가 하나라도 있으면 SUSPENDED, 없으면 CANCELED. 출처에 서스펜디드 코드가 없어 시작한 뒤 연기된 경기를 CANCELED 로 받으면 거래가 열려 중단 시점 점수를 보고 살 수 있다. 노게임이 POST(점수 있음)로 오면 거래가 막힌 채 남고, 경기 미종료 알림을 받은 운영자가 수동으로 취소한다. 2024 시즌 실제 자료의 노게임은 ABD(3회 1:0)였다
2. 운영자 수동 취소는 tb_games.manual_canceled_at(V7)으로 표시하고, 수집기는 출처가 같은 날로 무엇을 주든 고치지 않는다. 출처가 다른 날로 옮기면 다시 치르는 경기로 보고 표시를 지운다. 수동 FINAL 은 바로 정산돼 수집기가 어차피 고치지 않는다. 이 규칙이 없으면 운영자가 취소해도 다음 5분 수집이 SUSPENDED·IN_PROGRESS 로 되돌려 거래가 다시 막힌다(5단계 백엔드 코드부터 있던 빈틈)
3. 5분 수집의 출처 호출은 올해 개막일부터 한국시리즈 4승(정산된 경기)까지만. 그 밖에는 어제·오늘 미정산·미취소 경기가 남았을 때만. 06:00 일정 동기화(하루 1번)는 늘 부른다. 비시즌 5분 호출은 하루 약 577번이라 무료 한도 100번을 넘는다. 한국시리즈 판정은 홈 화면 시즌 상태와 같은 코드(SeasonProgressService)

## 7단계 백엔드 (계약 docs/api/analytics.md 밖에서 정한 것)
1. 가입 퍼널: domain SignupService 는 커밋 전에 SignupCompleted(userId, at) 스프링 이벤트만 낸다. analytics 의 리스너가 커밋 뒤(AFTER_COMMIT, 트랜잭션 없으면 바로) SIGNUP_DONE 을 센다. 카카오 인증 성공(KAKAO_AUTH_OK)은 api 의 로그인 성공 핸들러가 analytics 기록기를 바로 부른다. 퍼널 저장 예외는 삼키고 가입은 커밋된다
2. 가입 전 이탈 API: step 이 start·fail 이 아니면 400 INVALID_REQUEST(계약에 없던 응답). fail 의 reason 이 kakao_cancel 이 아니면(없음 포함) other. IP 한도는 request.getRemoteAddr() 기준(forward-headers-strategy native 라 프록시 뒤면 X-Forwarded-For 의 값)
3. POST /api/events 검사 순서: 요청 한도(429) → 동의(OFF·행 없음·탈퇴면 200 consent OFF, 본문은 보지 않음) → 묶음 검사(400 INVALID_BATCH: 64KB 초과, JSON 객체 아님, sentAt 없음·형식 오류, events 가 배열 아님, 51개 이상). sentAt 없음도 INVALID_BATCH 로 했다. 사전에 없는 화면 이름(screen)은 INVALID_PROPS, eventId·clientTs·anonId 형식 오류는 INVALID_FORMAT, 30자 넘는 screen·20자 넘는 appVersion·platform 은 TOO_LONG. preLogin 인데 anonId 가 없으면 INVALID_FORMAT
4. 수집 상태 개수: 브라우저 received = 받아들인 수(같은 eventId 재전송 포함), 서버 received = 버퍼가 실제로 저장한 수. dropped = 버퍼가 가득 참 + 저장 실패. 날짜는 받은 시각(received_at)의 한국 날짜. @TrackUsage 속성 식(SpEL)이 실패하거나 필수 속성이 틀리면 서버 INVALID_PROPS 로 센다. 선택 속성이 틀리면(예: 모르는 from) 그 속성만 빼고 남긴다
5. @TrackUsage 는 응답 상태를 보지 않고 '예외 없이 반환'이면 2xx 로 본다(analytics 가 웹 의존성을 갖지 않게). 지금 붙은 4곳은 정상 반환이 모두 200 이다
6. 동의 GET: 동의 행이 없으면 { state: OFF, changedAt: null, deletionPending: false }. 동의 시각은 DATETIME(6) 정밀도(마이크로초)로 잘라 저장·응답한다(PUT 응답과 다시 읽은 값이 같게)
7. 철회 삭제(04:00): OFF 인 사용자는 네 테이블 전부. ON 인데 데이터가 있는 사용자는 changed_at 이전(원본 received_at, 연결 linked_at, 요약 kst_day < changed_at 의 한국 날짜)을 지운다. ON 일 때만 저장하므로 이 규칙이 '껐다가 같은 날 다시 켜도 이전 기록은 지운다'를 만족하고 여러 번 돌아도 같다. 다시 켠 날의 요약은 04:30 일간 요약이 켠 뒤 받은 것으로 다시 만든다
8. 탈퇴 삭제(03:30): tb_event_raw 는 user_id 로만 지운다. 로그인 전 기록도 보낸 계정의 user_id 로 저장되므로 함께 지워지고, 같은 anon_id 로 다른 계정이 보낸 행은 그 계정 것이라 남긴다(계약 문구를 이렇게 고쳤다). 계정 행이 없는 user_id 의 분석 행(고아)도 지운다
9. ADM-01 접속 기록: tb_admin_audit_logs.target_id 가 NOT NULL 이라 0 을 넣는다. detail = {"screen":"ADM-01","range":"4w"}. 400(모르는 기간)이면 남기지 않는다
10. ADM-01 요약: DAU 는 어제 vs 7일 전, WAU 는 어제까지 7일 vs 그 전 7일, MAU 는 어제까지 28일 vs 7일 앞당긴 28일. 비교 창이 가장 이른 일간 요약 날짜보다 앞이면 previous·trend 가 null. D7 은 '7일째가 최근 7일(어제까지) 안에 든 가입자'(가입일이 어제-13 ~ 어제-7) 중 7일째 활성 비율, previous 는 한 주 앞 창의 비율(pct). trend 는 분자 인원 차이 3명 기준
11. ADM-01 퍼널: steps[].count·pct·display 는 대상 가입자 대비 도달률(5단계만 7일 안에 정산이 있었던 사람 대비). '정산 때 보유'는 7일 창 안의 첫 정산(tb_settlements.created_at) 직전까지의 체결로 다시 쌓은 보유가 하나라도 있으면 참. lowestStep 은 pct(i)/pct(i-1)이 가장 작은 단계(같으면 앞쪽). display 는 작은 표본 규칙을 그대로 쓴다(계약 예시의 "20/20명"은 실제로 "100%")
12. ADM-01 가입 전 이탈은 코호트 날짜 범위(cohortFrom~cohortTo)의 개수 합이다. 개수 테이블에 사람이 없어 내부 계정·미동의 사용자를 뺄 수 없다. leftAtConsent = max(0, 인증 성공 − 가입 완료)
13. ADM-01 리텐션: 5명 미만 주는 그 주 월요일의 달(범위 시작보다 앞이면 범위 시작의 달)로 합친다. 합친 행의 cohort 는 "yyyy-MM", label 은 "N월(5명 미만 주 합침)". 칸은 그 행 모든 사람의 그 주차가 끝났을 때만 값이 있고, 아니면 active 0, pct·level null, display "—"(프런트 스키마가 active 를 숫자로 받아서). 활성은 일간 요약 has_user_activity·주문(거절 포함)·리그 참여
14. ADM-01 기능 사용률: 고정 기능 10개(team_view, ranking_view, league_view, my_activity_view, menu_click, invite_share, order_submit, season_share, buy, sell)는 0명이어도 내려 주고 page_view:{화면}은 쓰인 화면만 더한다. 분모는 WAU. 정렬은 사용자 수 내림차순 → 이름. diff 는 지난 7일과 비교, 빼기 기호 U+2212
15. ADM-01 경기일: CANCELED 가 아닌 경기가 있는 날. 경기 종료 뒤 2시간 활동은 원본 이벤트(late 제외)·주문·리그 참여 시각으로 본다(일간 요약에는 시각이 없어서). 평균은 날마다 비율의 평균
16. ADM-01 수집 경고: 받은 수가 0 이면 버린 수나 거부 수가 1 이상일 때 경고. 요약 지연은 한국 시각 05:00 이후 오늘 완료 기록이 없을 때
17. 내 활동: 응답은 analytics 모듈의 record 를 그대로 쓴다(api 에 같은 모양 DTO 를 두지 않음). 앞으로의 시즌은 PRE_SEASON. 평가 손익의 가격은 그 시즌 tb_team_prices 의 마지막 행(MAX id). 배당 1위가 같으면 구단 번호가 작은 쪽. asOf 는 일간 요약 마지막 완료일 - 1 을 시즌 안으로 자른 값
18. 일간 요약은 '지금 동의가 ON 이고 탈퇴하지 않은' 사용자만, 동의를 켠 날(changed_at 의 한국 날짜) 이후 날짜와 켠 뒤 받은 원본만 만든다. 내부 계정도 요약은 만든다(지표에서만 뺀다)
19. 요청 한도는 1분 고정 창(분 경계에서 초기화)이다. 서버가 여러 대면 서버마다 센다
20. 수치 설정: app.analytics.*(버퍼 10,000, 1초, 중복 10초, 묶음 50개·64KB, late 3일, 한도 30·10, 캐시 5분, 원본 90일, 개수 1년, 삭제 1,000행, 요약 잠금 30분). 게임 규칙 수치가 아니라 설정 테이블이 아닌 yml 에 뒀다
21. 모든 모듈 컴파일에 -parameters 를 켰다(루트 build.gradle.kts). @TrackUsage 속성 식이 인자 이름(#from)을 읽기 때문(Boot 플러그인이 없는 analytics 테스트도 같게)
22. 화면 이름에서 login, signup_consent 를 뺐다(코디네이터 결정, 계약에 반영). 가입 전 화면은 기록하지 않는다
23. 처리방침 초안 제5조 2항을 '로그인 여부 확인 전 큐에 쌓을 수 있음, 로그아웃·OFF 면 보내지 않고 지움'으로 고치고, 로그인 완료 표시(가입 전 이탈 중복 방지)를 3항으로 더했다. 제1조 표의 사용 통계 문구는 가입 화면 문구와 같아 그대로 뒀다
24. k6 부하 측정은 테스트 소스의 LoadTestServerMain(:api:loadTestServer)이 test 프로필로 서버를 띄우고 세션을 직접 만든다. 측정 동안 사용자 한도를 풀었다. 측정 사용자는 is_internal 이고 끝날 때 지운다

## 7단계 프런트 (계약 docs/api/analytics.md 밖에서 정한 것)
1. 동의 게이트: 동의를 확인하기 전(로그인 확인 전 포함)에는 이벤트를 `preLogin: true`로 큐에만 쌓는다. 로그인이 확인되고 동의가 ON일 때만 보내고, 로그아웃 상태로 확인되면(`signed_out`) 큐를 비우고 그 뒤로는 쌓지 않는다. 로그인·가입 동의 화면은 page_view를 보내지 않는다(가입 전 화면은 기록하지 않는다)
2. `from=ranking`을 보내는 곳이 없다. 순위 화면에 구단 상세로 가는 링크가 없어서 값과 파서만 만들어 두었다
3. 화면 이름 대응: leagues는 `/leagues/new`·`/leagues/join`, league는 `/leagues/[id]`. `/league`(리다이렉트), `/my/withdraw`, `/my/privacy`는 page_view를 보내지 않는다(계약 화면 목록에 없음)
4. invite_share는 공유나 복사가 끝났을 때만(취소는 안 보냄), 정렬 menu_click은 정렬이 실제로 바뀔 때만 보낸다
5. 동의 게이트(`components/analytics/analytics-session.tsx`)는 `/api/me`와 GET 동의를 함께 쓰고 로그인 레이아웃((main), invite)에만 붙였다. 가입 동의 화면에는 붙이지 않는다(캐시된 `me=null`이 남으면 가입 직후 로그인 화면으로 튕긴다)
6. 동의 OFF를 localStorage에 기억해 새로 고친 뒤에도 큐를 만들지 않는다
7. 사용자가 바뀌거나 로그아웃·탈퇴하면 큐를 버리고 anon_id를 새로 만든다. 로그아웃은 menu_click(logout)을 남기고 최대 1.5초 전송을 시도한 뒤 진행한다. '이 기기에서 로그인한 적 있음' 표시(`kbo.loggedInOnce`)는 탈퇴해도 지우지 않는다
8. 전송 세부값: 화면을 모르면 `screen` 필드를 뺀다(null 아님). 요청 하나는 64,000바이트 이하, 숨김·닫힘 때 keepalive는 합계 64KB까지 보내고 나머지는 다음 방문에 보낸다. 백오프 10초부터 두 배씩 최대 5분, Retry-After를 따른다. 400이면 그 묶음을 버리고 401이면 게이트를 '확인 전'으로 돌린다. `platform: "web"`, `appVersion`은 package.json 버전
9. USR-04: 미리보기는 HTML, PNG는 Canvas 2D로 미리 만들어 둔다(Safari는 사용자 클릭 밖의 `share()`를 막는다). 카드의 서비스 주소는 `NEXT_PUBLIC_SITE_URL`, 없으면 현재 origin. 개막 전이면 지난 시즌 카드를 보여 준다
10. USR-02 '지난주보다'는 7일 전 스냅샷과 비교하고, 그날이 없으면 그 전 가장 가까운 날과 비교한다. /my 하위 화면에도 아래 탭을 둔다
11. ADM-01 퍼널(코디네이터가 고침): 서버의 `count·pct·display`는 가입자 대비 도달률이라, 막대 오른쪽의 '이전 단계의 N%'와 부제의 가장 낮은 전환 값은 프런트가 나눠 구한다. 분모가 같은 단계는 인원끼리 나누고 이전 단계가 10명 미만이면 '3/4명'. 분모가 다른 5단계는 도달률끼리 나누고(서버 lowestStep과 같은 계산), 어느 한쪽이 10명 미만이면 비율 대신 '정산 대상의 2/5명'. 제목은 5단계 분모 기준 'N명 중 M명(38%)'이고, 7일 안에 정산된 경기가 없으면 '첫 정산 보유는 아직 셀 수 없어요'
12. ADM-01 그 밖: DAU 날짜 라벨은 `ingest.kstDay`. 프로토타입의 '월요일 대비' 부제는 뺐다. 프런트에서 관리자 권한을 보지 않고 서버의 403을 받아 '관리자만 볼 수 있는 화면이에요'를 보여 준다. 비교 막대 회색(#B7BEC9)은 대비 기준에 못 미쳐 막대마다 값을 적고 화면 낭독기용 표를 같이 넣었다
13. Zod를 느슨하게 둔 곳: admin `asOf`, `lateRatio`, `summaryFinishedAt`, `pct`, `changedAt`, returnSeries `rank`는 null을 허용한다
