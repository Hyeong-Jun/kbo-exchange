# KBO 구단 가상 주식 거래소 — 백엔드

친구끼리 리그를 만들고 KBO 10개 구단을 주식처럼 사고팔아 시즌 수익률로 겨루는 모바일 웹 앱의 백엔드다. 가격은 실제 경기 결과로만 바뀌고, 이긴 구단을 들고 있으면 배당을 받는다. 실제 돈은 쓰지 않는다.

## 저장소

| 저장소 | 내용 |
| --- | --- |
| 이 저장소 | 백엔드(Spring Boot 4.1, Java 25), 설계 문서 `docs/` |
| `kbo-exchange-frontend` | 프런트(Next.js). 설계 문서는 이 저장소의 `docs/`를 본다 |

설계는 `docs/screens.md`(화면·규칙), `docs/analytics-design.md`(행동 분석), `docs/privacy-policy-draft.md`(개인정보)가 기준이다.

## 모듈

```
domain/     엔티티, 업무 규칙, 리포지토리, Flyway 마이그레이션. 웹 의존성 없음
api/        사용자 화면이 부르는 HTTP 서버 (8080)
batch/      스케줄러 서버: 경기 결과 수집, 정산, 스냅샷, 푸시 (8081)
analytics/  사용자 행동 분석: 이벤트 사전·수집, @TrackUsage, 일간 요약, 지표, 내 활동, 분석 데이터 삭제
```

모듈 안 패키지는 도메인별(`user`, `league`, `market`, `order`, `settlement`)로 나누고, 그 아래 `controller / domain / dto / repository / service`를 둔다. 공통은 `global`. 의존 방향은 ArchUnit 테스트가 지킨다.

## 로컬 실행

필요한 것: JDK 25, MariaDB 10.11.

1. DB와 계정을 만든다. 테스트용 DB는 테스트가 비우고 다시 만든다.

   ```sql
   CREATE DATABASE kbo_exchange      CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   CREATE DATABASE kbo_exchange_test CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
   CREATE USER 'kbo_app'@'localhost' IDENTIFIED BY '비밀번호';
   GRANT ALL PRIVILEGES ON kbo_exchange.*      TO 'kbo_app'@'localhost';
   GRANT ALL PRIVILEGES ON kbo_exchange_test.* TO 'kbo_app'@'localhost';
   ```

2. 환경 변수를 넣는다. 설정 파일에는 참조만 있고 값은 없다.

   | 변수 | 내용 |
   | --- | --- |
   | `KBO_DB_USERNAME`, `KBO_DB_PASSWORD` | DB 계정 |
   | `KAKAO_CLIENT_ID`, `KAKAO_CLIENT_SECRET` | 카카오 개발자 콘솔의 REST API 키와 Client Secret. 없으면 서버는 뜨지만 카카오 로그인만 실패한다 |
   | `APP_BASE_URL` | 프런트 출처. 기본 `http://localhost:3000`. 카카오 Redirect URI가 `{APP_BASE_URL}/api/auth/callback/kakao`, 리그 초대 링크가 `{APP_BASE_URL}/invite/{code}`가 된다 |
   | `OPS_ALERT_WEBHOOK_URL` | batch 서버의 운영자 알림(정산 지연, 경기 미종료, 개막일 없음) 웹훅. 슬랙 웹훅 주소 그대로, 디스코드는 웹훅 주소 끝에 `/slack`을 붙인다. 비밀값이라 저장소에 넣지 않는다. 없으면 로그로만 남긴다 |
   | `APP_COLLECTOR_SOURCE` | batch 서버의 경기 결과 출처. 기본 `none`. `api-sports`면 API-Sports에서 일정·결과를 받는다(아래) |
   | `API_SPORTS_KEY` | API-Sports 키(대시보드의 API Key). 비밀값이라 저장소에 넣지 않는다. 출처가 `api-sports`인데 비어 있으면 batch 서버가 뜨지 않는다 |

   카카오 개발자 콘솔([developers.kakao.com](https://developers.kakao.com))에서 앱을 만들고 다음을 설정한다(2026-12 콘솔 기준).

   - [카카오 로그인] > [사용 설정] > [상태]를 ON. 꺼져 있으면 로그인 때 KOE004.
   - [앱] > [플랫폼 키] > [REST API 키]에서 리다이렉트 URI `http://localhost:3000/api/auth/callback/kakao`를 등록한다. 한 글자라도 다르면 KOE006.
   - 같은 REST API 키 화면의 키 값이 `KAKAO_CLIENT_ID`, [클라이언트 시크릿]의 코드가 `KAKAO_CLIENT_SECRET`이다. 클라이언트 시크릿은 키를 만들 때 기본으로 켜져 있다.
   - 웹 도메인·JavaScript SDK 도메인은 등록하지 않아도 된다(서버가 REST API로 로그인한다). 동의항목은 아무것도 켜지 않는다(회원번호만 받는다).

   자세한 흐름은 `docs/api/auth.md`.

3. 서버를 띄운다. 테이블은 시작할 때 Flyway가 만든다.

   한 번에 띄우기: API·배치·프런트(옆 폴더 `kbo-exchange-frontend`)를 같이 띄우고, 다 뜨면 주소를 보여 준다. Ctrl+C(또는 Q)로 모두 끈다.

   ```powershell
   .\dev-up.cmd            # PC에서 보기: http://localhost:3000 (프런트는 pnpm dev)
   .\dev-up.cmd -Tunnel    # 휴대폰에서 보기: Cloudflare 임시 터널(cloudflared 필요). 프런트는 빌드해서 띄운다
   .\dev-up.cmd -Stop      # 창을 그냥 닫아 남은 서버 끄기
   ```

   - 실행할 때마다 백엔드 jar를 다시 빌드한다. 건너뛰려면 `-SkipBuild`, 배치를 빼려면 `-NoBatch`. 옵션 전체는 `scripts/dev-up.ps1` 머리말.
   - 로그는 `.run/logs/{api,batch,front,tunnel}.log`. 환경 변수가 터미널에 없으면 사용자·시스템 변수에서 읽어 온다.
   - `-Tunnel`은 켤 때마다 주소가 바뀐다. 출력된 `https://….trycloudflare.com/api/auth/callback/kakao`를 카카오 콘솔 리다이렉트 URI에 넣어야 로그인된다(클립보드에 복사해 준다). PC에서도 그 주소로 들어가야 로그인된다.

   따로 띄우기:

   ```powershell
   .\gradlew.bat :api:bootRun     # 사용자 API, http://localhost:8080/actuator/health
   .\gradlew.bat :batch:bootRun   # 스케줄러, http://localhost:8081/actuator/health
   ```

   batch 서버의 정기 작업(한국 시간):

   | 시각 | 작업 | 내용 |
   | --- | --- | --- |
   | 매일 03:30 | `WithdrawnUserPurgeJob` | 어제까지 탈퇴한 사용자의 분석 데이터(원본·식별자 연결·일간 요약·구단 조회 기록)를 먼저 지우고, 거래·동의 기록과 계정을 지운다(`docs/api/home.md` '탈퇴 처리', `docs/api/analytics.md` '배치') |
   | 매일 04:00 | `AnalyticsConsentPurgeJob` | 사용 통계를 끈 사용자의 분석 데이터를 모두 지우고, 다시 켠 사용자는 다시 켜기 전 기록을 지운다. 끝난 시각을 `tb_job_runs`에 남긴다(개인정보 설정의 '삭제 대기' 기준) |
   | 매일 04:10 | `LoginLogPurgeJob` | 3개월 지난 로그인 기록을 지운다(`docs/api/auth.md` '로그인 기록') |
   | 매일 04:30 | `DailyActivitySummaryJob` | 어제·그제·사흘 전의 사용자별 일간 요약과 구단 조회 기록을 날짜마다 지우고 다시 만든다. `tb_job_runs` 잠금(30분)으로 한 번만 돈다. 05:00까지 안 끝나면 관리자 화면에 '주의' |
   | 매일 04:50 | `AnalyticsRetentionJob` | 받은 지 90일 지난 원본 이벤트를 1,000행씩, 1년 지난 가입 전 이탈·수집 상태 개수를 지운다 |
   | 5분마다 | `SettlementJob` | 어제·오늘 경기 수집(시즌 기간에만 출처 호출) → 종료 경기 정산 → 빠진 순위 스냅샷 채우기(`docs/api/settlement.md`) |
   | 매일 06:00 | `GameScheduleSyncJob` | 오늘부터 60일 일정 수집 |
   | 1분마다 | `OpsAlertJob` | 종료 30분 뒤 미정산 경기, 시작 6시간 뒤에도 종료·취소되지 않은 경기를 찾아 운영자에게 알린다(경기마다 1번) |
   | 매시 5분 | `SeasonResetJob` | 1월 1일 시즌 초기화가 아직이면 한다(자금·기준가를 처음으로) |

   경기 결과 출처 어댑터는 설정 `app.collector.source`로 고른다. 기본 `none`은 아무것도 가져오지 않으므로 결과는 운영자 수동 입력으로만 들어온다.

   API-Sports로 켜기:

   ```powershell
   $env:APP_COLLECTOR_SOURCE = 'api-sports'
   $env:API_SPORTS_KEY = '<대시보드의 키>'   # 터미널에만 넣는다. 파일에 적지 않는다
   .\gradlew.bat :batch:bootRun
   ```

   - 무료 키는 2022~2024 시즌만 받을 수 있다(그 밖의 시즌은 응답 `errors.plan`으로 거절되고 수집기는 WARN만 남긴다). 시즌 중에는 유료 구독이 필요하다.
   - 하루 호출량: 시즌 기간(올해 개막일 ~ 한국시리즈 끝)에는 5분마다 어제·오늘을 날짜마다 1번씩 부르므로 288 × 2 = 576번, 여기에 06:00 일정 동기화(60일이라 시즌 전체 1번, 해가 걸치면 2번)를 더해 약 577~578번이다. 무료 한도(하루 100번)를 넘는다. 비시즌에는 5분 수집이 출처를 부르지 않아(어제·오늘 미정산 경기가 남았을 때만) 하루 1~2번이다.
   - 응답 헤더의 남은 호출 수가 20번 아래로 내려가면 WARN 로그를 남긴다. 키는 로그·예외 메시지에 남기지 않는다.

4. 운영 데이터를 DB에 직접 넣는다(화면이 없다).

   ```sql
   -- 운영자 지정(수동 정산 API POST /api/admin/games/{gameId}/result). 역할은 요청마다 DB에서 읽는다
   UPDATE tb_users SET role = 'ADMIN' WHERE id = ?;
   -- 시즌마다 정규시즌 개막일. 이 날 앞선 경기는 시범경기로 보고 저장하지 않는다. 없으면 그 시즌 경기를 저장하지 않는다
   INSERT INTO tb_seasons (season_year, opening_date, created_at, updated_at)
   VALUES (2027, '2027-03-27', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
   ON DUPLICATE KEY UPDATE opening_date = VALUES(opening_date), updated_at = UTC_TIMESTAMP(6);
   ```

## 테스트

```powershell
.\gradlew.bat build
```

H2와 Testcontainers를 쓰지 않는다. 테스트는 환경 변수로 받은 MariaDB의 `kbo_exchange_test`에 붙어, Flyway로 비우고 처음부터 다시 만든 뒤 실제 DDL 위에서 돈다. CI에서는 MariaDB 서비스 컨테이너를 같은 환경 변수로 쓴다.

## 부하 측정 (k6)

수집 API(`POST /api/events`)를 로컬에서 잰다. k6는 `winget install GrafanaLabs.k6`로 설치한다.

```powershell
# 1. 서버: test 프로필(kbo_exchange_test)로 api 서버를 8080에 띄우고 가짜 내부 계정 세션 100개를 load/k6/sessions.json에 쓴다
.\gradlew.bat :api:loadTestServer --args="--users=100"
# 2. 다른 창에서 측정
k6 run -e VUS=10 -e DURATION=60s load/k6/ingest.js
# 3. 서버 창에서 Ctrl+C (만든 사용자·세션·원본 이벤트를 지운다)
```

- 로그인 세션은 테스트 소스의 실행 클래스(`LoadTestServerMain`)가 세션 저장소에 직접 만든다. 운영 jar에는 테스트용 로그인 경로가 없다.
- 측정 동안 사용자당 1분 30번 한도는 푼다(한도는 `AnalyticsFlowTest`가 따로 확인한다). 가상 사용자마다 세션 하나로, 쉬지 않고 이벤트 20개짜리 묶음(약 5.8KB)을 보낸다.

기준치(2026-12-12, 한 번 잼). 조건: Windows 11, Ryzen 7 5700X3D 8코어·RAM 32GB 한 대에서 서버·k6·MariaDB 10.11(로컬 설치, 기본 설정)을 함께 돌림. Java 25, Hikari 기본 풀(10), 사용 통계 ON 사용자 100명, 60초.

| 가상 사용자 | 요청/초 | 이벤트/초 | p50 | p95 | p99 | 오류율 |
| --- | --- | --- | --- | --- | --- | --- |
| 10 | 711 | 14,209 | 8.8ms | 26.4ms | 86.2ms | 0% |
| 50 | 405 | 8,090 | 88.1ms | 343.0ms | 504.4ms | 0% |

- 50명은 10명 측정 뒤(원본 약 85만 행이 쌓인 상태)에 쟀다. 동시 요청이 DB 연결 풀(10)보다 많아지면 기다림이 늘어 처리량이 오히려 줄었다.
- 설계 규모(100명이 하루 150개, 트래커는 10초마다 또는 20개마다 보냄)는 초당 1요청도 안 된다. 목표치는 운영 환경에서 처음 잰 뒤 정한다(`docs/analytics-design.md` '테스트').

## DB 규칙

- 테이블은 Flyway SQL(`domain/src/main/resources/db/migration`)로만 만든다. JPA `ddl-auto`는 `validate`다.
- 모든 실제 테이블 이름은 `tb_`로 시작한다. 문서의 이름(`price_rules`)은 논리 이름이다. Flyway 이력 테이블도 `tb_flyway_schema_history`다.
- 시각은 UTC로 저장한다. 컬럼은 `DATETIME(6)`, 엔티티는 `Instant`, JDBC 세션 시간대와 Hibernate 시간대를 UTC로 고정한다. 날짜(경기일, 집계일)는 한국 시간으로 나눈다.
- 수치(2%, 0.3%p, 최대 4%, 배당 0.2%, 1,000,000P)는 코드 상수가 아니라 `tb_price_rules`에서 읽는다. 규칙 한 벌이 한 행이고, 바꿀 때는 새 행을 넣는다.

## 구조 결정

왜 이렇게 만들었는지 짧게 적는다. 자세한 규칙은 `CLAUDE.md`.

- **모듈형 모놀리스, 서버 둘.** 코드는 한 저장소의 Gradle 멀티 모듈이고, 실행 파일은 `api`와 `batch` 둘이다. 정산이 돌아도 API 응답이 느려지지 않고, 배치가 죽어도 조회는 된다. 두 서버는 같은 DB와 같은 `domain` 모듈을 쓰므로 정산은 트랜잭션 하나로 끝난다.
- **MSA는 하지 않았다.** 경기 하나가 끝나면 기준가 갱신, 배당, 거래 마감 해제, 스냅샷이 함께 일어난다. 서비스를 나누면 이것이 분산 트랜잭션이 되고, 이미 있는 정산 지연·수동 정산 규칙 위에 서비스 간 실패 처리가 더해진다. 트래픽(친구 리그, 구단 10개, 하루 최대 5경기)은 그 비용을 정당화하지 않는다. DB를 공유한 채 서비스만 나누는 것은 분산 모놀리스라 하지 않았다. 떼어낼 일이 생기면 설계상 가장 느슨한 `analytics`부터 별도 서비스·별도 DB·이벤트 전달로 뗀다.
- **DDD는 정산에만.** 리그 만들기, 약관 동의, 조회 화면은 도메인별 패키지 + 계층형으로 단순하게 둔다. 복잡한 곳은 정산 하나다. 거기에만 애그리거트와 도메인 이벤트를 쓴다.
  - 애그리거트 `GameSettlement`는 경기 하나의 정산이다. 두 구단의 새 기준가, 멤버별 정산 내역(가격 변동·배당), 주당 배당을 한 번에 만들고 불변식(종료 경기만, 한 번만, 수동 정산이면 운영자 ID)을 지킨다. 가격 행·배당 입금·`settled_at`과 함께 한 트랜잭션에 저장한다.
  - 계산은 `PriceChangeCalculator`(스프링·DB 없는 순수 클래스) 한 곳이다. 정산 배치와 시즌 시뮬레이터가 같은 클래스를 쓰므로 시뮬레이션 결과가 실제 정산과 어긋나지 않는다.
  - 저장되면 `GameSettled` 이벤트가 나가고, 커밋 뒤 리스너가 순위 스냅샷을 찍는다. 스냅샷이 실패해도 정산은 되돌리지 않고 다음 배치가 채운다. 웹 푸시는 발송 방법이 정해지면 같은 이벤트에 붙인다.
  - 동시성은 잠금 순서로 푼다: 경기 행 → 두 구단 행 → 보유자 멤버 행. 배치와 운영자가 같은 경기를 동시에 정산해도 경기 행에서 줄을 서 한쪽만 정산된다.
- **포트는 두 곳.** 경기 결과 출처와 웹 푸시 발송은 바뀔 가능성이 크다(출처는 API-Sports로 정했지만 유료라 바꿀 수 있고, 푸시 방법은 아직이다). 이 둘만 인터페이스(포트)로 두고 구현을 뗀다. 수집 포트 `GameResultSource`는 출처 형식을 `SourceGame`으로 바꿔 주기만 하고, 시범경기·개막일·구단 매핑·서스펜디드 보호 같은 공통 규칙은 포트 앞의 수집기가 지킨다. 그래서 출처를 바꿔도 규칙은 다시 만들지 않는다. DB 접근까지 전부 포트로 감싸는 헥사고날은 이 규모에서 비용이 더 크다.
  - 어댑터 `ApiSportsGameResultSource`는 API-Sports 응답의 상태 코드·`week`·구단 ID를 `SourceGame`으로 옮기고 더블헤더 순번만 매기며, 설정 `app.collector.source=api-sports`일 때만 빈이 된다. 응답 모양이 바뀌어도 이 클래스 하나만 고친다.
- **운영자 웹훅은 포트가 아니다.** 정산 지연 알림은 운영자 한 사람에게 가는 디스코드·슬랙 웹훅 하나다. 디스코드와 슬랙 모두 같은 슬랙 형식 본문을 받으므로 바꿀 구현이 없고, 실패해도 사용자 기능에 영향이 없다(알림 행에 시도 횟수를 남기고 다시 보낸다). 그래서 batch의 평범한 컴포넌트(`OpsWebhookClient`)로 두었다. 포트를 늘리면 '포트는 출처가 바뀔 외부 연동에만'이라는 기준이 흐려진다.
- **analytics는 모놀리스 안의 모듈.** 사용자 행동 분석은 별도 서비스가 아니라 `analytics` Gradle 모듈로 두고 같은 DB를 쓴다(2026-12-12 결정).
  - 이유: 100명 규모에서 별도 서비스·DB·메시지 브로커는 운영 비용만 늘린다. 대신 떼어낼 수 있게 경계를 지금 그어 둔다: `analytics → domain`만 의존하고, `domain`은 analytics를 모른다(가입 완료는 `SignupCompleted` 스프링 이벤트로만 알린다). analytics는 웹·서블릿·스케줄을 쓰지 않고, 컨트롤러는 `api`, 일정은 `batch`에 있다. 분석 테이블에는 업무 테이블로 가는 FK가 없고 JPA 엔티티도 없다(`JdbcClient` 네이티브 SQL). 세 규칙은 ArchUnit이 지킨다.
  - 분석 쓰기는 업무 트랜잭션 밖이다: 서버 사용 기록은 `@TrackUsage` Aspect가 메모리 버퍼에 넣고 1초마다 묶어 저장한다. 버퍼가 차거나 저장이 실패하면 버리고 개수만 센다. 그래서 분석 저장에서 DB 오류가 나도 조회·주문은 성공한다(테스트로 확인).
  - 뗄 때의 경로: ① 분석 테이블(`tb_event_raw` 등 6개)을 새 DB로 옮긴다(FK가 없어 그대로 옮겨진다). ② analytics가 읽는 업무 테이블(사용자·동의·주문·리그 참여·정산·스냅샷)은 지금 SQL로 직접 읽으므로, 업무 쪽이 이벤트(가입, 동의 변경, 탈퇴, 주문 체결, 리그 참여, 정산)를 내고 analytics가 받아 자기 DB에 복제본을 만드는 방식으로 바꾼다. 처음에는 같은 DB의 아웃박스 테이블, 규모가 커지면 메시지 브로커. ③ `@TrackUsage`의 버퍼 저장을 HTTP나 브로커 전송으로 바꾼다. ④ 수집·관리자·내 활동 컨트롤러를 새 서비스로 옮기고 프런트 프록시 경로만 바꾼다. 탈퇴·철회 삭제는 이벤트를 받아 analytics가 스스로 지운다.
- **QueryDSL은 첫 동적 쿼리 때.** 거래 내역 필터(MY-01)나 관리자 검색(ADM-01)이 생기는 단계에서 OpenFeign이 이어받은 QueryDSL을 넣는다. 지금 넣으면 쓰는 곳이 없다.
