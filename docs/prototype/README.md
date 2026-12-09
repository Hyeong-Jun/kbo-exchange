# 화면 프로토타입

화면 설계 캔버스에서 가져온 참고 자료다. 화면별 설명은 `docs/screens.md`에 있다.

## screens/: 화면 그림

캔버스의 화면을 실제 크기(모바일 390×844, 관리자 1600px 폭)로 찍은 그림이다.

- 주황색 번호는 `docs/screens.md`의 '번호별 동작' 번호다. 실제 화면에는 넣지 않는다.
- 관리자 대시보드의 '예시 데이터 · 실제 수치 아님' 배지도 실제 화면에는 없다.
- 숫자와 날짜는 모두 예시다.

| 그림 | 화면 | 원본 |
| --- | --- | --- |
| `HOME-01.png` | 홈 | `Home.dc.html` |
| `MKT-01.png` | 시세 | `Market.dc.html` |
| `MKT-02.png` | 구단 상세 | `TeamDetail.dc.html` |
| `ORD-01.png` | 매수 시트 | `OrderSheet.dc.html` |
| `LEG-01.png` | 리그 순위 | `League.dc.html` |
| `MY-01.png` | 마이 | `My.dc.html` |
| `USR-01.png` | 약관 동의 | `SignupConsent.dc.html` |
| `USR-02-consent.png` | 내 활동 (사용 통계 동의) | `MyActivity.dc.html` |
| `USR-02-no-consent.png` | 내 활동 (미동의) | `MyActivityNoConsent.dc.html` |
| `USR-03.png` | 개인정보 설정 | `Settings.dc.html` |
| `USR-03-withdraw.png` | 개인정보 설정, 철회 확인 | `SettingsWithdraw.dc.html` |
| `USR-04.png` | 시즌 결산 카드 | `SeasonCard.dc.html` |
| `ADM-01.png` | 관리자 대시보드 | `Main.dc.html` |

## source/: 원본 마크업

캔버스 전용 템플릿 형식(`<sc-if>`, `<sc-for>`, `<dc-import>`, `{{값}}`)이라 브라우저에서 바로 열면 제대로 보이지 않는다. 색, 글꼴 크기, 간격, 문구를 정확히 가져올 때 읽는다. 컴포넌트 구조는 React에 맞게 새로 짠다.

- 글꼴: Noto Sans KR (400, 500, 700)
- 오르면 빨강, 내리면 파랑

눌러 보며 동작을 확인하려면 원본 캔버스를 연다(claude.ai, 작성자 계정에서만 열린다): [KBO 구단 거래소 화면 설계서](https://claude.ai/artifact/K55zst2SG4tnY8VniAWZAA)
