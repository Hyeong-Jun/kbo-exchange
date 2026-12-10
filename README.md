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
analytics/  사용자 행동 분석 수집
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

   카카오 개발자 콘솔([developers.kakao.com](https://developers.kakao.com))에서 앱을 만들고 다음을 등록한다. 플랫폼 Web 사이트 도메인 `http://localhost:3000`, 카카오 로그인 활성화, Redirect URI `http://localhost:3000/api/auth/callback/kakao`, Client Secret '사용함'. 동의 항목은 아무것도 켜지 않는다(회원번호만 받는다). 자세한 흐름은 `docs/api/auth.md`.

3. 서버를 띄운다. 테이블은 시작할 때 Flyway가 만든다.

   ```powershell
   .\gradlew.bat :api:bootRun     # 사용자 API, http://localhost:8080/actuator/health
   .\gradlew.bat :batch:bootRun   # 스케줄러, http://localhost:8081/actuator/health
   ```

   batch 서버의 정기 작업(한국 시간):

   | 시각 | 작업 | 내용 |
   | --- | --- | --- |
   | 매일 03:30 | `WithdrawnUserPurgeJob` | 어제까지 탈퇴한 사용자의 거래·동의 기록과 계정을 지운다(`docs/api/home.md` '탈퇴 처리') |
   | 매일 04:10 | `LoginLogPurgeJob` | 3개월 지난 로그인 기록을 지운다(`docs/api/auth.md` '로그인 기록') |

## 테스트

```powershell
.\gradlew.bat build
```

H2와 Testcontainers를 쓰지 않는다. 테스트는 환경 변수로 받은 MariaDB의 `kbo_exchange_test`에 붙어, Flyway로 비우고 처음부터 다시 만든 뒤 실제 DDL 위에서 돈다. CI에서는 MariaDB 서비스 컨테이너를 같은 환경 변수로 쓴다.

## DB 규칙

- 테이블은 Flyway SQL(`domain/src/main/resources/db/migration`)로만 만든다. JPA `ddl-auto`는 `validate`다.
- 모든 실제 테이블 이름은 `tb_`로 시작한다. 문서의 이름(`price_rules`)은 논리 이름이다. Flyway 이력 테이블도 `tb_flyway_schema_history`다.
- 시각은 UTC로 저장한다. 컬럼은 `DATETIME(6)`, 엔티티는 `Instant`, JDBC 세션 시간대와 Hibernate 시간대를 UTC로 고정한다. 날짜(경기일, 집계일)는 한국 시간으로 나눈다.
- 수치(2%, 0.3%p, 최대 4%, 0.5%, 1,000,000P)는 코드 상수가 아니라 `tb_price_rules`에서 읽는다. 규칙 한 벌이 한 행이고, 바꿀 때는 새 행을 넣는다.

## 구조 결정

왜 이렇게 만들었는지 짧게 적는다. 자세한 규칙은 `CLAUDE.md`.

- **모듈형 모놀리스, 서버 둘.** 코드는 한 저장소의 Gradle 멀티 모듈이고, 실행 파일은 `api`와 `batch` 둘이다. 정산이 돌아도 API 응답이 느려지지 않고, 배치가 죽어도 조회는 된다. 두 서버는 같은 DB와 같은 `domain` 모듈을 쓰므로 정산은 트랜잭션 하나로 끝난다.
- **MSA는 하지 않았다.** 경기 하나가 끝나면 기준가 갱신, 배당, 거래 마감 해제, 스냅샷이 함께 일어난다. 서비스를 나누면 이것이 분산 트랜잭션이 되고, 이미 있는 정산 지연·수동 정산 규칙 위에 서비스 간 실패 처리가 더해진다. 트래픽(친구 리그, 구단 10개, 하루 최대 5경기)은 그 비용을 정당화하지 않는다. DB를 공유한 채 서비스만 나누는 것은 분산 모놀리스라 하지 않았다. 떼어낼 일이 생기면 설계상 가장 느슨한 `analytics`부터 별도 서비스·별도 DB·이벤트 전달로 뗀다.
- **DDD는 정산에만.** 리그 만들기, 약관 동의, 조회 화면은 도메인별 패키지 + 계층형으로 단순하게 둔다. 복잡한 곳은 정산 하나다. 거기에만 애그리거트와 도메인 이벤트(`GameSettled` → 배당·스냅샷·푸시)를 쓴다.
- **포트는 두 곳.** 경기 결과 출처와 웹 푸시 발송은 아직 정하지 않았고 바뀔 가능성이 크다. 이 둘만 인터페이스(포트)로 두고 구현을 뗀다. DB 접근까지 전부 포트로 감싸는 헥사고날은 이 규모에서 비용이 더 크다.
- **QueryDSL은 첫 동적 쿼리 때.** 거래 내역 필터(MY-01)나 관리자 검색(ADM-01)이 생기는 단계에서 OpenFeign이 이어받은 QueryDSL을 넣는다. 지금 넣으면 쓰는 곳이 없다.
