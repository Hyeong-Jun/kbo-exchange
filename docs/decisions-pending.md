# 자율 진행 중 보수적으로 정한 것 (사용자 검토 대기)

설계 문서에 없어 에이전트가 임시로 정한 항목이다. 사용자가 확정하면 코드·문서를 같은 변경에서 고치고 이 파일에서 지운다.

2026-12-12 사용자와 1~7단계 항목을 모두 훑었다. 닉네임(가입 때 입력, 마이에서 변경), 운영자명·문의 이메일(배포 환경 변수), 주문 시트 기본 수량(10주)은 고쳐서 반영했고, 나머지는 만든 그대로 확정해 지웠다. 지운 목록은 git 기록(커밋 0cf8bd2의 이 파일)에 남아 있다.

## 닉네임 (2026-12-12)
1. 허용 문자: 앞뒤 공백을 자른 뒤 한글 완성형(가-힣)·영문·숫자만. 가운데 공백, 특수문자, 이모지, 자음·모음만('ㅋㅋ')은 받지 않는다. 길이 2~10자와 중복 허용은 사용자 확정(docs/api/auth.md '닉네임 규칙')
2. 빈 문자열·공백만 있는 값은 400 INVALID_NICKNAME(입력 안내 문구가 보이게). INVALID_REQUEST는 nickname 키가 없거나 null일 때만
3. 가입 요청에서 필수 동의 누락과 닉네임 위반이 함께 있으면 REQUIRED_AGREEMENT_MISSING이 먼저 나간다(검사 순서: 본문 → 가입 세션 401 → 약관 버전 409 → 필수 동의 → 닉네임)
4. 서버는 Java strip()으로 앞뒤 공백을 자른다(리그 이름과 같음). JS trim()과 달리 NBSP·BOM은 자르지 않아 거부하지만, 프런트가 자른 값을 보내므로 결과는 같다. 한글 분해형(NFD)은 정규화하지 않고 거부한다
5. V2 마이그레이션의 tb_users.nickname 컬럼 주석('입력 화면이 아직 설계에 없어 NULL 허용')은 옛 설명이다. 적용된 파일은 고칠 수 없어 그대로 두었다(주석만이라 새 마이그레이션을 만들지 않음)
6. 프런트 입력칸: 규칙 위반 문구는 칸을 벗어난 뒤(blur)나 서버가 INVALID_NICKNAME을 줬을 때만 띄운다(한글 조합 중 깜빡임 방지, 리그 이름 칸과 같음). maxLength는 두지 않는다. placeholder '예: 잠실불패'
7. 가입 화면 남은 항목 안내: '닉네임과 필수 항목 N개가 남았어요' / '닉네임을 정해 주세요' / '필수 항목 N개가 남았어요'. 서버가 INVALID_NICKNAME을 주면 '가입하지 못했어요' 대신 칸 아래 문구와 포커스
8. 닉네임 변경 성공: '닉네임을 바꿨어요' 토스트(3초, (main) 레이아웃의 FlashToastHost)와 함께 /my로 replace. me·순위·리그 상세 쿼리를 다시 읽고, 초대 미리보기(inviterNickname)는 다시 읽지 않는다

## 사용자가 할 일
- VS Code 재시작 후 폴더 kbo-exchange → kbo-exchange-backend (프런트 CLAUDE.md/README 경로, Claude 메모리 폴더 복사)
- 카카오 개발자 앱 생성, KAKAO_CLIENT_ID / KAKAO_CLIENT_SECRET / APP_BASE_URL 환경 변수
- pnpm exec playwright install chromium (Playwright 1.65.2는 chromium-1255를 쓴다)
- innodb_buffer_pool_size 512M (관리자 PowerShell)
- 운영자 지정 `UPDATE tb_users SET role='ADMIN' WHERE id=?`, 웹훅 환경 변수 OPS_ALERT_WEBHOOK_URL(디스코드는 주소 끝 /slack), 시즌마다 개막일 SQL(README '로컬 실행' 4)
- 2027 시즌 시범경기(3월) 전에 API-Sports 유료 구독

## 배포를 정할 때 할 일
- 프런트 환경 변수 NEXT_PUBLIC_OPERATOR_NAME, NEXT_PUBLIC_CONTACT_EMAIL(약관·처리방침 빈칸). 처리방침의 나머지 빈칸(호스팅 업체, 서버 위치, 백업, 시행일)과 전문가 확인 3가지는 docs/privacy-policy-draft.md '공개 전에 할 일'
- 요청 본문 크기 제한을 앞단 웹 서버에 건다. `/api/events`는 본문을 다 읽은 뒤 64KB를 검사하고, 로그인 없이 부르는 `/api/events/signup`은 크기 제한이 없다
- 앞단이 X-Forwarded-For를 채우게 한다. 없으면 로그인 기록·감사 기록의 IP가 프록시 주소가 되고, 가입 전 이탈 개수의 IP 한도(1분 10번)를 모든 사람이 나눠 쓴다
- 카카오 '연결 끊기' 알림(콜백)을 받아 탈퇴로 처리하는 기능. 처리방침 제1조가 약속하고 있지만 공개 주소가 있어야 만들 수 있다
- 웹 푸시 발송 방법(정하면 push_permission·push_open 이벤트, 발송 기록, MY-01 '알림 설정'을 함께 만든다)
