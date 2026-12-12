# KBO 구단 가상 주식 거래소

친구끼리 리그를 만들고 KBO 10개 구단을 주식처럼 사고팔아 시즌 수익률로 겨루는 모바일 웹 앱이다. 가격은 실제 경기 결과로만 바뀌고, 이긴 구단을 들고 있으면 배당을 받는다. 실제 돈은 쓰지 않는다. 포트폴리오용 프로젝트다.

## 설계 문서

구현 전에 해당 부분을 읽는다. 설계는 이 저장소의 `docs/`가 기준이다.

| 파일 | 내용 | 읽을 때 |
| --- | --- | --- |
| `docs/screens.md` | 서비스 규칙, 화면 목록, 화면별 동작·API·로그·상태·완료 기준 | 화면이나 API를 만들기 전에 그 화면 절 |
| `docs/analytics-design.md` | 사용자 행동 분석: 이벤트 사전, 테이블, 수집 구조, 지표, 테스트 | 거래소 테이블을 설계할 때(분석에 필요한 컬럼), 분석 단계 |
| `docs/privacy-policy-draft.md` | 개인정보 처리방침 초안, 보관 기간 근거 | 가입, 탈퇴, 로그인 기록, 보관 기간을 다룰 때 |
| `docs/prototype/` | 화면 그림(PNG)과 원본 마크업 | 프런트 화면을 만들 때 |
| `docs/api/*.md` | 단계별 API 계약(경로, 요청·응답, 테이블). 화면 설계서의 '(제안)' 경로를 확정한 것 | 그 단계의 API나 화면을 만들기 전에. 프런트와 백엔드가 같은 파일을 본다 |
| `docs/decisions-pending.md` | 자율 진행 중 설계에 없어 임시로 정한 것. 사용자가 확정하면 코드·문서를 고치고 거기서 지운다 | 그 단계 코드를 다시 만질 때 |

문서와 코드가 어긋나거나 문서에 없는 결정이 필요하면 임의로 정하지 말고 먼저 묻는다. 결정되면 코드와 문서를 같은 변경에서 고친다.

## 저장소

저장소는 둘이다. 설계 문서(`docs/`)와 이 파일은 백엔드 저장소에만 두고, 프런트 저장소의 CLAUDE.md는 여기를 가리킨다.

- 백엔드: 이 저장소. 폴더 이름은 1단계가 끝나면 `kbo-exchange` → `kbo-exchange-backend`로 바꾼다(VS Code를 다시 켤 때 사용자가 바꾼다).
- 프런트: `e:\hyeongJun_develop\kbo-exchange-frontend`

## 스택

- 백엔드: Spring Boot 4.1, Java 25. 기본 패키지 `com.kboexchange`
  - Gradle 멀티 모듈로 된 모듈형 모놀리스. `domain`(엔티티, 규칙, 리포지토리. 웹 의존성 없음), `api`(사용자 HTTP 서버), `batch`(스케줄러 서버: 경기 결과 수집, 정산, 스냅샷, 푸시), `analytics`(행동 분석 수집). `api`와 `batch`는 따로 띄우는 서버지만 DB는 하나고 정산은 트랜잭션 하나다.
  - 모듈 안 패키지는 도메인별(`user`, `league`, `market`, `order`, `settlement` 등)로 나누고, 각 도메인 아래 `controller / domain / dto / repository / service`. 공통은 `global/{common, config, exception, filter, interceptor}`.
  - 모듈·패키지 의존 규칙은 ArchUnit 테스트로 강제한다.
  - DDD는 정산(`settlement`)에만 제대로 쓴다: 애그리거트와 도메인 이벤트(예: `GameSettled` → 배당, 스냅샷, 푸시). 다른 도메인은 계층형으로 단순하게 둔다. 헥사고날 포트·어댑터는 외부 연동 두 곳(경기 결과 수집, 웹 푸시 발송)에만 쓴다. 이유는 README '구조 결정'에 적는다.
  - DTO는 Java record. Lombok은 쓰지 않는다.
  - QueryDSL은 아직 넣지 않는다. ADM-01 지표는 필터가 바뀌지 않는 고정 집계라 네이티브 SQL(`JdbcClient`)로 쓴다(2026-12-12). 필터가 바뀌는 첫 동적 쿼리가 나올 때 OpenFeign 포크(`io.github.openfeign.querydsl`)를 Boot 4 호환 버전으로 확인해 넣고, 조회 전 flush 규칙을 함께 정한다.
  - 인증: 카카오 OAuth는 api 서버가 Spring Security OAuth2 Client로 처리하고, 세션은 서버 세션 + HttpOnly 쿠키(Spring Session JDBC, `tb_spring_session`). JWT는 쓰지 않는다(탈퇴·로그아웃 즉시 무효화, 프록시 구조와 맞음). CSRF는 쿠키 `XSRF-TOKEN` + 헤더 `X-XSRF-TOKEN`. 자세한 계약은 `docs/api/auth.md`. 운영자는 `tb_users.role = ADMIN`(DB에서 직접 지정)이고, 역할은 요청마다 DB에서 읽는다.
  - `price_rules`: 규칙 한 벌이 한 행. `effective_from`(한국 날짜)부터 적용되며, 정산은 경기일에 유효한 행을 쓴다. 수치를 바꿀 때는 행을 고치지 않고 새 행을 넣는다. 컬럼은 `docs/screens.md` MKT-02 절에 있다.
  - 경기 일정·결과 출처: API-Sports 야구 API(KBO 리그 ID 5). 키는 환경 변수 `API_SPORTS_KEY`로만 받는다. 무료 키는 2022~2024 시즌만 보여서 시즌 중(3월 시범경기 전 ~ 한국시리즈)에만 유료 구독한다. KBO 홈페이지와 네이버 스포츠는 robots.txt와 약관이 자동 수집을 금지해 쓰지 않는다(2026-12-10 확인). 출처가 시범경기를 구분해 주지 않으므로 운영자가 시즌마다 정규시즌 개막일을 `tb_seasons`에 넣는다. 출처는 수집 포트 뒤에 둔다.
  - MSA로 쪼개지 않는다. 7단계에서도 `analytics`를 같은 DB를 쓰는 모듈로 두기로 했다(2026-12-12). 업무 코드(domain)는 analytics를 모르고 스프링 이벤트로만 알린다. 나중에 떼어낼 일이 생기면 `analytics`부터 별도 서비스·별도 DB·이벤트 전달로 뗀다(경로는 README '구조 결정').
- 프런트: Next.js(App Router) + TypeScript + Tailwind v4 + shadcn/ui + pnpm. 서버 상태는 TanStack Query, 응답 검증은 Zod, 테스트는 Vitest와 Playwright. 사용자 화면은 모바일 웹(기준 폭 390px), 관리자 화면(ADM-01)만 PC 웹
  - 폴더: `app/(auth)`, `app/(main)/(그룹)/화면`, `app/api/[...path]`(백엔드 프록시), `middleware.ts`(로그인 확인), `components/{도메인}`, `components/ui`, `hooks`, `lib/{api, types}`, `public`
- DB: MariaDB 10.11. 개발용 `kbo_exchange`, 테스트용 `kbo_exchange_test`(둘 다 utf8mb4 / utf8mb4_unicode_ci). 계정 정보는 환경 변수 `KBO_DB_USERNAME`, `KBO_DB_PASSWORD`로 받고, 설정 파일에는 참조만 둔다.
- 빌드: 백엔드는 Gradle(Kotlin DSL, wrapper 사용), 프런트는 Vite + npm
- DB 마이그레이션: Flyway. 번호를 붙인 SQL 파일에 MariaDB DDL을 직접 쓴다. JPA `ddl-auto`로 테이블을 만들지 않는다.
- 테이블 이름 규칙: 실제 테이블은 모두 `tb_`로 시작한다(예: `tb_price_rules`, `tb_users`, `tb_orders`). Flyway 이력 테이블도 `spring.flyway.table`로 `tb_flyway_schema_history`로 둔다. 설계 문서의 `price_rules`, `users.is_internal` 같은 이름은 논리 이름이고 실제 테이블은 접두사를 붙인 것이다. 이름은 소문자 snake_case, 복수형은 문서를 따른다.
- 테스트: H2와 Testcontainers를 쓰지 않고, 환경 변수로 받은 MariaDB 10.11에서 실제 DDL로 돌린다. 테스트는 `kbo_exchange_test`를 비우고 Flyway로 처음부터 다시 만든다. CI를 만들면 MariaDB 서비스 컨테이너를 같은 환경 변수로 쓴다.

Spring Boot 4는 3.x와 다른 점이 있다(예: Jackson 3). 라이브러리 버전이나 예제 코드를 가져올 때 4.x 기준인지 확인한다.

### 아직 정하지 않은 것

처음 필요해지는 시점에 사용자에게 묻는다.

- 배포 환경, 웹 푸시 발송 방법(7단계 뒤로 미룸. 정하면 `push_permission`·`push_open` 이벤트, 발송 기록, MY-01 '알림 설정'을 함께 만든다)

## 이 PC의 제약

- BIOS 가상화가 꺼져 있어 Docker가 돌지 않는다. 그래서 로컬에 MariaDB 10.11(서비스 `MariaDB`, 포트 3306)을 설치해 개발과 테스트에 쓴다.
- MySQL 8.0 서비스(`MYSQL80`)도 깔려 있지만 쓰지 않는다. 3306을 잡지 않도록 수동 시작으로 바꿔 두었다.
- `KBO_DB_*` 환경 변수는 시스템 변수로 들어 있다. 변수를 넣기 전에 켠 VS Code와 그 터미널에는 보이지 않으므로 VS Code를 다시 시작해야 한다.

## 구현 순서

한 단계씩 진행한다. 단계마다 테스트를 통과시키고 사용자에게 결과를 보여 준 뒤 다음으로 간다.

1. 뼈대: 백엔드 멀티 모듈·프런트 프로젝트, MariaDB 연결(Flyway), 설정 테이블(`price_rules`), ArchUnit 테스트
2. 가입과 로그인: 카카오 로그인, 약관 동의(USR-01의 필수 동의), 로그인 기록(일시, IP)
3. 리그: 리그 만들기, 초대 링크로 참여, 자금 1,000,000P 지급
4. 구단과 기준가, 주문 체결과 보유: MKT-01, MKT-02, ORD-01
5. 정산 배치: 경기 결과로 가격 변동과 배당, 거래 마감, 정산 지연과 수동 정산(MKT-02 정산 규칙), 1월 1일 시즌 초기화. 배당 밸런스를 확인할 시즌 시뮬레이터를 batch 모듈의 테스트 도구로 함께 만든다(화면 없음)
6. 순위, 홈, 마이: LEG-01, HOME-01, MY-01
7. 사용자 행동 분석: `docs/analytics-design.md`의 '구현 순서' 1~9. 시즌 결산 카드(USR-04)는 내 활동 단계에서 함께 만든다

2~6단계에서 거래소 테이블을 만들 때 분석에 필요한 컬럼을 처음부터 넣는다. 나중에 넣으면 그전 데이터를 분석할 수 없다.

- 내부·테스트 계정 표시: `users.is_internal`
- 초대 ID: `league_members.invite_id`
- 주문 ID: `orders.client_order_id`
- 거절된 주문도 저장: `orders.status`(FILLED/REJECTED), `reject_reason`
- 알림 발송 기록: `push_messages.push_id`, `sent_at`
- 일간 수익률·순위 스냅샷

## 도메인 규칙

자세한 내용은 `docs/screens.md`의 '핵심 규칙'과 MKT-02 절.

- 수치(2%, 0.3%p, 최대 4%, 배당 0.2%, 1,000,000P)는 코드 상수로 두지 않고 설정 테이블에서 읽는다.
- 기준가는 정산 배치에서만 계산해 저장한다. API와 화면은 계산하지 않고 저장된 값을 쓴다.
- 주문은 그 구단 경기가 시작되면 정산이 끝날 때까지 거절한다. 서스펜디드 경기는 재개 경기가 정산될 때까지 거절한다.
- 기준가는 1P 미만을 반올림하고(HALF_UP), 배당은 1P 미만을 버린다.
- 시즌은 정규시즌 개막부터 한국시리즈 끝까지다. 시범경기는 가격과 배당에 반영하지 않는다. 한국시리즈가 끝나면 12월 31일까지 최종 순위를 그대로 두고, 1월 1일(한국 시간)에 모든 리그의 자금과 구단 기준가를 처음으로 돌린다.
- 시각은 UTC로 저장하고, 날짜(경기일, 집계일)는 한국 시간으로 나눈다.
- 분석 기록은 업무 트랜잭션 밖에서 쓴다. 분석 저장이 실패해도 주문과 조회는 성공해야 한다.
- 사용 통계에 동의하지 않은 사용자는 분석 기록을 남기지 않는다.
- 탈퇴하면 다음 날 그 사람의 거래 기록과 분석 기록을 지운다. 익명으로 남기지 않는다. 로그인 기록만 3개월 보관한 뒤 지운다.
- 화면 색: 오르면 빨강, 내리면 파랑.

## 작업 규칙

- 답, 문서, 주석은 한국어로 쓴다.
- git commit과 push는 사용자가 승인한 뒤에만 한다. 커밋 메시지 규칙은 사용자가 따로 알려 준다.
- 회사 코드, 고객 데이터, 인증 정보(토큰, 비밀번호, 키)를 저장소에 넣지 않는다. `.env`와 키 파일은 `.gitignore`에 넣는다.
- 실명 같은 개인정보를 코드, 문서, 테스트 데이터에 넣지 않는다. 테스트 사용자는 가짜 이름을 쓴다.
- 설계에 없는 기능을 더하거나 설계와 다르게 만들어야 하면 먼저 묻는다.
