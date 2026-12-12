// 수집 API(POST /api/events) 부하 측정. docs/api/analytics.md '수집 API', README '부하 측정'.
//
// 1. 서버: .\gradlew.bat :api:loadTestServer --args="--users=100"
//    (test 프로필로 8080 에 api 서버를 띄우고, 가짜 내부 계정 세션을 load/k6/sessions.json 에 쓴다)
// 2. 측정: k6 run load/k6/ingest.js            (기본: 가상 사용자 50명, 60초, 묶음당 이벤트 20개)
//          k6 run -e VUS=10 -e DURATION=30s -e EVENTS=20 load/k6/ingest.js
// 3. 끝: 서버 창에서 Ctrl+C (만든 사용자·세션·분석 행을 지운다)
//
// 가상 사용자마다 세션 하나를 쓰고, 처음에 CSRF 쿠키를 받은 뒤 쉬지 않고 묶음을 보낸다(최대 처리량 측정).
import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const EVENTS_PER_BATCH = Number(__ENV.EVENTS || 20);
const SESSIONS = JSON.parse(open('./sessions.json'));

const acceptedEvents = new Counter('accepted_events');

export const options = {
  scenarios: {
    ingest: {
      executor: 'constant-vus',
      vus: Number(__ENV.VUS || 50),
      duration: __ENV.DURATION || '60s',
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{name:ingest}': ['p(95)<500'],
  },
  // 세션·CSRF 쿠키를 반복마다 지우지 않는다(로그인 상태로 계속 보내는 브라우저와 같게)
  noCookiesReset: true,
  summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

let csrfToken = null;
const anonId = crypto.randomUUID();

function ensureLogin() {
  if (csrfToken) {
    return;
  }
  const session = SESSIONS[(__VU - 1) % SESSIONS.length];
  const jar = http.cookieJar();
  jar.set(BASE, 'SESSION', session);
  const res = http.get(`${BASE}/api/auth/csrf`, { tags: { name: 'csrf' } });
  check(res, { 'csrf 204': (r) => r.status === 204 });
  csrfToken = jar.cookiesForURL(BASE)['XSRF-TOKEN'][0];
}

function batch() {
  const now = new Date().toISOString();
  const events = [];
  for (let i = 0; i < EVENTS_PER_BATCH; i++) {
    events.push({
      eventId: crypto.randomUUID(),
      name: 'page_view',
      anonId,
      screen: 'market',
      clientTs: now,
      props: { screen: 'market', from_screen: 'home' },
      appVersion: 'k6',
      platform: 'k6',
      preLogin: false,
    });
  }
  return JSON.stringify({ sentAt: now, events });
}

export default function () {
  ensureLogin();
  const res = http.post(`${BASE}/api/events`, batch(), {
    headers: { 'Content-Type': 'application/json', 'X-XSRF-TOKEN': csrfToken },
    tags: { name: 'ingest' },
  });
  const ok = check(res, {
    '200': (r) => r.status === 200,
    'all accepted': (r) => r.status === 200 && r.json('accepted') === EVENTS_PER_BATCH,
  });
  if (ok) {
    acceptedEvents.add(EVENTS_PER_BATCH);
  }
}
