// 측정 B: 그룹 행 장애 주입. 잠긴 그룹 행 하나가 상관없는 API까지 번지나 (회원 행 3-11의 그룹판, 문서 15 10절)
//
// - reads: 게스트 앱 열기(지도 요약 -> 통계 -> 목록 -> 내 정보) 초당 RATE번, 처음부터 끝까지 일정
// - waiters: 잠긴 그룹의 앨범에 같은 기록을 다시 담기. 매번 그룹 행을 FOR UPDATE로 잠그는 요청이라,
//   hold-group-lock.sh로 그 행을 잡아 두면 잠금 대기 한도만큼 커넥션을 쥐고 기다리다 503으로 끝난다.
//   초당 0 -> 2 -> 5 -> 10 -> 20번, 단계마다 STEP_MINUTES분.
//
// 우테코 내부 서버 전용. 내부 서버 nginx는 dev-api.map-mory.com 이름으로만 앱에 넘긴다(IP로 오면 기본 서버 404).
// 그런데 그 이름의 DNS는 새 개발 서버를 가리킬 수 있어서, 이름은 그대로 쓰고 연결만 내부 서버 IP로 고정한다(k6 hosts).
//   k6 run -e INTERNAL_IP=3.37.255.17 -e TARGET=internal $(cat group-lock-k6.env) k6-group-lock-inject.js 2>&1 | tee b1.txt
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend, Rate, Counter } from 'k6/metrics';

const HOST = 'dev-api.map-mory.com';
const BASE = 'https://' + HOST;
const INTERNAL_IP = __ENV.INTERNAL_IP || '';
const RATE = Number(__ENV.RATE || 10);
const TOKEN = __ENV.GROUP_TOKEN || '';
const GROUP = __ENV.GROUP_ID;
const ALBUM = __ENV.ALBUM_ID;
const RECORD = Number(__ENV.RECORD_ID);
if (__ENV.TARGET !== 'internal') throw new Error('-e TARGET=internal 이 필요하다 (우테코 내부 서버 전용)');
if (!/^\d+\.\d+\.\d+\.\d+$/.test(INTERNAL_IP)) throw new Error('-e INTERNAL_IP=<내부 서버 IP> 가 필요하다');
if (!TOKEN || !GROUP || !ALBUM || !RECORD) throw new Error('group-lock-k6.env 값이 필요하다');

const readLatency = new Trend('read_latency', true);
const readOk = new Rate('read_ok');
const waitLatency = new Trend('wait_latency', true);
const waitStatus = new Counter('wait_status');
const readStatus = new Counter('read_status');

const STEPS = [0, 2, 5, 10, 20];
const STEP_MIN = Number(__ENV.STEP_MINUTES || 2);
const TOTAL_MIN = STEP_MIN * STEPS.length;
const WAIT_STATUSES = [200, 201, 400, 401, 403, 404, 409, 429, 500, 503];
const ADD_URL = `${BASE}/api/v1/groups/${GROUP}/albums/${ALBUM}/entries`;
const ADD_BODY = JSON.stringify({ travelRecordId: RECORD });
const GROUP_HEADERS = { Authorization: 'Bearer ' + TOKEN, 'Content-Type': 'application/json' };

const scenarios = {
  reads: {
    executor: 'constant-arrival-rate', exec: 'reads', rate: RATE, timeUnit: '1s',
    duration: TOTAL_MIN + 'm', preAllocatedVUs: 40, maxVUs: 400,
  },
};
STEPS.forEach((w, i) => {
  if (w === 0) return;
  scenarios['w' + w] = {
    executor: 'constant-arrival-rate', exec: 'waiter', rate: w, timeUnit: '1s',
    duration: STEP_MIN + 'm', startTime: (i * STEP_MIN) + 'm',
    preAllocatedVUs: w * 3, maxVUs: w * 10, tags: { step: 'w' + w },
  };
});

const thresholds = { read_ok: [{ threshold: 'rate>0.80', abortOnFail: false, delayAbortEval: '20s' }] };
STEPS.forEach((w) => {
  thresholds[`read_latency{step:w${w}}`] = ['p(99)<300'];
  thresholds[`read_ok{step:w${w}}`] = ['rate>0.995'];
  [500, 503].forEach((s) => { thresholds[`read_status{step:w${w},status:${s}}`] = ['count>=0']; });
  if (w > 0) {
    thresholds[`wait_latency{step:w${w}}`] = ['p(99)<600000'];
    WAIT_STATUSES.forEach((s) => { thresholds[`wait_status{step:w${w},status:${s}}`] = ['count>=0']; });
  }
});

export const options = {
  hosts: { [HOST]: INTERNAL_IP },
  setupTimeout: '3m',
  scenarios,
  thresholds,
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  const me = http.get(BASE + '/api/v1/members/me', { headers: GROUP_HEADERS });
  if (me.status !== 200) throw new Error('GROUP_TOKEN 확인 실패: GET /members/me -> ' + me.status + ' (bash group-lock-prepare.sh --token)');
  // 잠금과 토큰을 같은 요청으로 확인한다. 잠겨 있으면 약 1초(1~3초) 기다린 뒤 503이어야 한다.
  const probe = http.post(ADD_URL, ADD_BODY, { headers: GROUP_HEADERS, timeout: '10s' });
  if (probe.status !== 503) {
    const why = probe.status === 200 ? '그룹 행이 안 잠겨 있음(hold-group-lock.sh를 먼저 켜기)'
      : probe.status === 401 ? '토큰 만료(group-lock-prepare.sh --token)' : '확인 필요';
    throw new Error('lock probe: POST entries -> ' + probe.status + ' ' + probe.timings.duration.toFixed(0)
      + 'ms. ' + why + ' ' + String(probe.body).slice(0, 120));
  }
  console.log('lock probe ok: 503 after ' + probe.timings.duration.toFixed(0) + 'ms, group ' + GROUP);
  const t = [];
  for (let i = 0; i < 20; i++) {
    const r = http.post(BASE + '/api/v1/auth/login/guest');
    if (r.status !== 200) break;
    t.push(r.json('data.accessToken'));
    sleep(0.2);
  }
  if (t.length === 0) throw new Error('no guest token');
  console.log('start ' + new Date().toISOString() + ' guests ' + t.length);
  return { t: t, start: Date.now() };
}

const READS = [
  '/api/v1/travel-records/map-summary',
  '/api/v1/travel-records/statistics',
  '/api/v1/travel-records?page=0&size=20',
  '/api/v1/members/me',
];

function currentStep(start) {
  const i = Math.min(STEPS.length - 1, Math.floor((Date.now() - start) / (STEP_MIN * 60000)));
  return 'w' + STEPS[i];
}

export function reads(d) {
  const tok = d.t[Math.floor(Math.random() * d.t.length)];
  const step = currentStep(d.start);
  for (const p of READS) {
    const r = http.get(BASE + p, { headers: { Authorization: 'Bearer ' + tok }, tags: { step: step } });
    const ok = check(r, { 'read 200': (x) => x.status === 200 });
    readOk.add(ok, { step: step });
    readLatency.add(r.timings.duration, { step: step });
    if (r.status !== 200) {
      readStatus.add(1, { step: step, status: String(r.status) });
    }
  }
}

export function waiter() {
  const r = http.post(ADD_URL, ADD_BODY, { headers: GROUP_HEADERS, timeout: '10s' });
  waitLatency.add(r.timings.duration);
  waitStatus.add(1, { status: String(r.status) });
  if (r.status !== 503 && r.status !== 500 && __ITER < 1) {
    console.warn('waiter ' + r.status + ' ' + String(r.body).slice(0, 120));
  }
}

export function teardown() {
  console.log('end ' + new Date().toISOString());
}
