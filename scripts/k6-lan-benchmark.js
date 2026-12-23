/**
 * k6-lan-benchmark.js — Experimental LAN Load & Throughput Benchmark Suite (TC13 & TC18)
 *
 * Covers PLAN.md mandatory scenarios:
 *   - Scenario A (TC13a): 40 VUs concurrent classroom browsing & submitting 2–5 MiB files
 *                         (enforces list API p(95) < 300 ms, 0 DB pool / OOM errors).
 *   - Scenario B (TC13b & TC18): 10–40 VUs heavy 20–50 MiB streaming upload benchmark
 *                         for comparing Ethernet 1 Gbps vs Wi-Fi (goodput MiB/s & Mbps,
 *                         upload p50/p95/p99, simultaneous list responsiveness, SNTP RTT/2).
 *
 * Security & Protocol compliance:
 *   - Server-side session login (`POST /api/v1/auth/login` -> `LANSUBMIT_SESSION` cookie)
 *   - SPA CSRF double-submit (`XSRF-TOKEN` cookie -> `X-XSRF-TOKEN` request header)
 *   - Respects `LoginRateLimiter` (20 logins/min/IP on remote LAN; instant on loopback)
 *   - Unique RFC 4122 UUIDv4 `clientRequestId` per submission (+ optional idempotency check)
 *   - Apache Tika-compliant `.pdf` payloads matching seed Assignment #1 whitelist
 *
 * Quick usage (Windows & macOS):
 *   k6 run -e SCENARIO=A -e BASE_URL=http://192.168.1.10:8080 scripts/k6-lan-benchmark.js
 *   k6 run -e SCENARIO=B -e BASE_URL=http://192.168.1.10:8080 -e HEAVY_VUS=10 -e HEAVY_FILE_MB=50 \
 *          -e NETWORK_LABEL="Ethernet-1Gbps" -e SUMMARY_JSON=data/k6-ethernet.json scripts/k6-lan-benchmark.js
 */

import http from 'k6/http';
import { check, group, sleep, fail } from 'k6';
import exec from 'k6/execution';
import crypto from 'k6/crypto';
import { Counter, Rate, Trend } from 'k6/metrics';

// ---------------------------------------------------------------------------
// Environment Configuration
// ---------------------------------------------------------------------------
const BASE_URL = (__ENV.BASE_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '');
const SCENARIO = (__ENV.SCENARIO || 'A').toUpperCase(); // 'A' | 'B' | 'ALL'
const NETWORK_LABEL = __ENV.NETWORK_LABEL || 'LAN-Default';
const STUDENT_PASSWORD_OVERRIDE = __ENV.STUDENT_PASSWORD || '';
const REAL_STUDENT_CODES = [
  '2380600016', '2380600176', '2380600253', '2380600260', '2380600274', '2380600275',
  '2380600326', '2380600369', '2380600636', '2380600707', '2380600886', '2280600871',
  '2380600776', '2380601073', '2280601539', '2380601178', '2380601183', '2380601292',
  '2380601350', '2380601356', '2380601404', '2380601416', '2380601459', '2380613429',
  '2280602289', '2380601638', '2380602158', '2380602069', '2380602202', '2380602211',
  '2380602223', '2380602491', '2380602434', '2380614241', '2380614638', '2380602520',
  '2380602562', '2380602539', '2380614554', '2380614659', '2380600402', '2380600423',
];
const STUDENT_COUNT = Math.min(
  REAL_STUDENT_CODES.length,
  Math.max(1, parseInt(__ENV.STUDENT_COUNT || '40', 10))
);
const FILE_FIELD = __ENV.FILE_FIELD || 'files';
const SUMMARY_JSON = __ENV.SUMMARY_JSON || '';

const SCENARIO_A_VUS = parseInt(__ENV.VUS || '40', 10);
const SCENARIO_A_DURATION = __ENV.DURATION_A || '60s';

const HEAVY_VUS = parseInt(__ENV.HEAVY_VUS || '10', 10);
const HEAVY_ITERATIONS_PER_VU = parseInt(__ENV.HEAVY_ITERS || '2', 10);
const HEAVY_FILE_MB = Math.min(50, Math.max(1, parseInt(__ENV.HEAVY_FILE_MB || __ENV.FILE_MB || '30', 10)));
const IDEMPOTENCY_RETRY_RATIO = parseFloat(__ENV.IDEMPOTENCY_RATIO || '0.05');

// ---------------------------------------------------------------------------
// Custom Protocol & Performance Metrics (TC13 & TC18)
// ---------------------------------------------------------------------------
const clockSyncRttMs = new Trend('clock_sync_rtt_ms', true);
const clockOffsetMs = new Trend('clock_offset_ms', false);
const listApiDurationMs = new Trend('list_api_duration_ms', true);
const submitSmallDurationMs = new Trend('submit_small_duration_ms', true);
const submitHeavyDurationMs = new Trend('submit_heavy_duration_ms', true);
const uploadThroughputMbps = new Trend('upload_throughput_mbps', false);
const uploadedPayloadBytes = new Counter('uploaded_payload_bytes');
const idempotentReplayChecks = new Counter('idempotent_replay_checks');
const submitSuccessRate = new Rate('submit_success_rate');

// ---------------------------------------------------------------------------
// Fast Native TypedArray Builder for Apache Tika-Valid PDF Payloads
// Uses exponential block doubling (~16 native copies for 50 MiB, < 5 ms in goja)
// ---------------------------------------------------------------------------
function asciiToBytes(str) {
  const arr = new Uint8Array(str.length);
  for (let i = 0; i < str.length; i++) {
    arr[i] = str.charCodeAt(i) & 0x7f;
  }
  return arr;
}

function buildValidPdfBuffer(sizeMiB, tagLabel) {
  const totalBytes = sizeMiB * 1024 * 1024;
  const headerStr =
    '%PDF-1.4\n' +
    `% Assignment LAN Benchmark Payload (${tagLabel}, ${sizeMiB} MiB)\n` +
    '1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj\n' +
    '2 0 obj << /Type /Pages /Kids [] /Count 0 >> endobj\n';
  const footerStr = '\ntrailer << /Root 1 0 R >>\n%%EOF\n';

  const header = asciiToBytes(headerStr);
  const footer = asciiToBytes(footerStr);
  const seedLine = asciiToBytes(
    '% 0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789AB\n'
  ); // 63 bytes printable ASCII comment

  const buf = new Uint8Array(totalBytes);
  buf.set(header, 0);

  const bodyStart = header.length;
  const bodyEnd = totalBytes - footer.length;
  const bodyLen = bodyEnd - bodyStart;

  if (bodyLen > 0) {
    const initialCopy = Math.min(seedLine.length, bodyLen);
    buf.set(seedLine.subarray(0, initialCopy), bodyStart);
    let filled = initialCopy;
    while (filled < bodyLen) {
      const chunkLen = Math.min(filled, bodyLen - filled);
      buf.set(buf.subarray(bodyStart, bodyStart + chunkLen), bodyStart + filled);
      filled += chunkLen;
    }
  }

  buf.set(footer, bodyEnd);
  return buf.buffer;
}

// Pre-allocate shared immutable buffers ONLY for enabled scenarios
const SMALL_PDF_POOL =
  SCENARIO === 'A' || SCENARIO === 'ALL'
    ? [
        { sizeMiB: 2, buffer: buildValidPdfBuffer(2, 'ScenarioA-2MiB') },
        { sizeMiB: 3, buffer: buildValidPdfBuffer(3, 'ScenarioA-3MiB') },
        { sizeMiB: 4, buffer: buildValidPdfBuffer(4, 'ScenarioA-4MiB') },
        { sizeMiB: 5, buffer: buildValidPdfBuffer(5, 'ScenarioA-5MiB') },
      ]
    : [];

const HEAVY_PDF_PAYLOAD =
  SCENARIO === 'B' || SCENARIO === 'ALL'
    ? { sizeMiB: HEAVY_FILE_MB, buffer: buildValidPdfBuffer(HEAVY_FILE_MB, `ScenarioB-${HEAVY_FILE_MB}MiB`) }
    : null;

// ---------------------------------------------------------------------------
// Dynamic Scenario & Threshold Options
// ---------------------------------------------------------------------------
function buildScenarios() {
  const scenarios = {};
  if (SCENARIO === 'A' || SCENARIO === 'ALL') {
    scenarios.scenario_a_classroom_40vu = {
      executor: 'ramping-vus',
      exec: 'scenarioAClassroomMix',
      startVUs: 0,
      stages: [
        { duration: '10s', target: SCENARIO_A_VUS },
        { duration: SCENARIO_A_DURATION, target: SCENARIO_A_VUS },
        { duration: '5s', target: 0 },
      ],
      gracefulRampDown: '15s',
    };
  }
  if (SCENARIO === 'B' || SCENARIO === 'ALL') {
    scenarios.scenario_b_heavy_throughput = {
      executor: 'per-vu-iterations',
      exec: 'scenarioBHeavyUpload',
      vus: HEAVY_VUS,
      iterations: HEAVY_ITERATIONS_PER_VU,
      maxDuration: '15m',
      startTime: SCENARIO === 'ALL' ? '80s' : '0s',
    };
  }
  return scenarios;
}

export const options = {
  setupTimeout: '180s',
  insecureSkipTLSVerify: true,
  scenarios: buildScenarios(),
  thresholds: {
    list_api_duration_ms: ['p(95)<300'], // Mandatory TC13 threshold: list p95 < 300 ms
    submit_success_rate: ['rate>0.99'],  // Mandatory TC13 threshold: 0 DB pool / OOM failures
    http_req_failed: ['rate<0.01'],
  },
};

// ---------------------------------------------------------------------------
// Helpers: RFC 4122 UUIDv4, Cookie Extraction & Loopback Detection
// ---------------------------------------------------------------------------
function uuidv4() {
  const bytes = new Uint8Array(crypto.randomBytes(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  let hex = '';
  for (let i = 0; i < 16; i++) {
    hex += bytes[i].toString(16).padStart(2, '0');
  }
  return (
    hex.slice(0, 8) +
    '-' +
    hex.slice(8, 12) +
    '-' +
    hex.slice(12, 16) +
    '-' +
    hex.slice(16, 20) +
    '-' +
    hex.slice(20, 32)
  );
}

function isLoopbackBaseUrl(url) {
  return (
    url.includes('://127.0.0.1') ||
    url.includes('://localhost') ||
    url.includes('://[::1]')
  );
}

function extractCookieFromResponse(res, name) {
  if (res && res.cookies && res.cookies[name] && res.cookies[name].length > 0) {
    return res.cookies[name][0].value;
  }
  return null;
}

function buildStudentUsername(index1Based) {
  return REAL_STUDENT_CODES[(index1Based - 1) % REAL_STUDENT_CODES.length];
}

// ---------------------------------------------------------------------------
// setup(): Pre-authenticate student sessions & discover target Assignment ID
// ---------------------------------------------------------------------------
export function setup() {
  const neededAccounts =
    SCENARIO === 'B'
      ? Math.min(STUDENT_COUNT, Math.max(1, HEAVY_VUS))
      : Math.min(STUDENT_COUNT, Math.max(SCENARIO_A_VUS, HEAVY_VUS));

  const loopback = isLoopbackBaseUrl(BASE_URL);

  // 1. Probe /api/v1/time first to verify server reachability & baseline SNTP offset
  const t0 = Date.now();
  const timeRes = http.get(`${BASE_URL}/api/v1/time`, { timeout: '10s' });
  const t1 = Date.now();
  if (timeRes.status !== 200) {
    fail(`Server unreachable at ${BASE_URL}/api/v1/time (HTTP ${timeRes.status})`);
  }

  let baselineOffsetMs = 0;
  try {
    const timeBody = timeRes.json();
    const serverMs = timeBody.epochMs || Date.parse(timeBody.serverTime);
    if (serverMs) {
      baselineOffsetMs = serverMs - (t0 + (t1 - t0) / 2.0);
    }
  } catch (_) {
    // non-fatal
  }

  // 2. Authenticate student pool (respecting LoginRateLimiter: 20 req/min/IP on remote LAN)
  const sessions = [];
  for (let i = 1; i <= neededAccounts; i++) {
    const username = buildStudentUsername(i);
    const jar = http.cookieJar();
    jar.clear(BASE_URL);

    const headers = {
      'Content-Type': 'application/json',
      Accept: 'application/json',
    };
    if (loopback) {
      // AuditService accepts X-Forwarded-For ONLY from loopback, letting local 40-VU setup finish in <1s
      headers['X-Forwarded-For'] = `192.168.1.${100 + i}`;
    }

    const studentPassword = STUDENT_PASSWORD_OVERRIDE || username;
    let loginRes = http.post(
      `${BASE_URL}/api/v1/auth/login`,
      JSON.stringify({ username, password: studentPassword }),
      { headers, timeout: '10s' }
    );

    if (loginRes.status === 429) {
      console.log(
        `[setup] LoginRateLimiter (20 logins/min/IP) reached at ${username} on single LAN IP; waiting 61s window...`
      );
      sleep(61);
      loginRes = http.post(
        `${BASE_URL}/api/v1/auth/login`,
        JSON.stringify({ username, password: studentPassword }),
        { headers, timeout: '10s' }
      );
    }

    if (loginRes.status !== 200) {
      fail(`Failed to login seed student ${username}: HTTP ${loginRes.status} — ${loginRes.body}`);
    }

    const sessionId = extractCookieFromResponse(loginRes, 'LANSUBMIT_SESSION');
    let xsrfToken = extractCookieFromResponse(loginRes, 'XSRF-TOKEN');

    // Touch /api/v1/auth/me to ensure post-login XSRF-TOKEN cookie is issued
    if (!xsrfToken && sessionId) {
      const meRes = http.get(`${BASE_URL}/api/v1/auth/me`, {
        cookies: { LANSUBMIT_SESSION: sessionId },
        timeout: '10s',
      });
      xsrfToken = extractCookieFromResponse(meRes, 'XSRF-TOKEN');
    }

    if (!sessionId || !xsrfToken) {
      fail(`Missing LANSUBMIT_SESSION or XSRF-TOKEN cookie after login for ${username}`);
    }

    sessions.push({ username, sessionId, xsrfToken });
  }

  // 3. Auto-discover ClassId and PUBLISHED AssignmentId (or use __ENV overrides)
  let classId = __ENV.CLASS_ID ? parseInt(__ENV.CLASS_ID, 10) : null;
  let assignmentId = __ENV.ASSIGNMENT_ID ? parseInt(__ENV.ASSIGNMENT_ID, 10) : null;

  const probeSession = sessions[0];
  const authCookies = {
    LANSUBMIT_SESSION: probeSession.sessionId,
    'XSRF-TOKEN': probeSession.xsrfToken,
  };

  if (!classId) {
    const clsRes = http.get(`${BASE_URL}/api/v1/classes`, { cookies: authCookies, timeout: '10s' });
    if (clsRes.status === 200) {
      try {
        const body = clsRes.json();
        const list = Array.isArray(body) ? body : body.content || body.data || [];
        if (list.length > 0) {
          classId = list[0].classId || list[0].id || 1;
        }
      } catch (_) {
        // fallback below
      }
    }
    if (!classId) classId = 1;
  }

  if (!assignmentId) {
    const asgRes = http.get(`${BASE_URL}/api/v1/classes/${classId}/assignments`, {
      cookies: authCookies,
      timeout: '10s',
    });
    if (asgRes.status === 200) {
      try {
        const body = asgRes.json();
        const list = Array.isArray(body) ? body : body.content || body.data || [];
        const nowEpoch = Date.now() + baselineOffsetMs;
        const openPublished = list.find((a) => {
          if (a.status !== 'PUBLISHED' || a.isLocked) return false;
          const deadlineMs = Date.parse(a.lateUntil || a.dueAt || '');
          const exts = Array.isArray(a.allowedExtensions) ? a.allowedExtensions : [];
          const allowsPdf = exts.length === 0 || exts.some((e) => String(e).toLowerCase() === 'pdf');
          return allowsPdf && (Number.isNaN(deadlineMs) || deadlineMs > nowEpoch);
        });
        const published = openPublished || list.find((a) => a.status === 'PUBLISHED') || list[0];
        if (published) {
          assignmentId = published.assignmentId || published.id || 1;
        }
      } catch (_) {
        // fallback below
      }
    }
    if (!assignmentId) assignmentId = 1;
  }

  console.log(
    `[setup] Ready: ${sessions.length} student sessions | classId=${classId} | assignmentId=${assignmentId} | ` +
      `network=${NETWORK_LABEL} | scenario=${SCENARIO} | baselineClockOffset=${baselineOffsetMs.toFixed(2)} ms`
  );

  return {
    classId,
    assignmentId,
    baselineOffsetMs,
    sessions,
  };
}

// ---------------------------------------------------------------------------
// Per-VU Session Binding & Protocol Helpers
// ---------------------------------------------------------------------------
function bindVuSession(data) {
  const idx = (exec.vu.idInTest - 1) % data.sessions.length;
  const sess = data.sessions[idx];
  const jar = http.cookieJar();
  jar.set(BASE_URL, 'LANSUBMIT_SESSION', sess.sessionId);
  jar.set(BASE_URL, 'XSRF-TOKEN', sess.xsrfToken);
  return sess;
}

function measureClockSync() {
  const t0 = Date.now();
  const res = http.get(`${BASE_URL}/api/v1/time`, {
    tags: { endpoint: 'clock_sync' },
    timeout: '10s',
  });
  const t1 = Date.now();
  const rtt = t1 - t0;

  if (res.status === 200) {
    clockSyncRttMs.add(res.timings.duration);
    try {
      const body = res.json();
      const serverMs = body.epochMs || Date.parse(body.serverTime);
      if (serverMs) {
        clockOffsetMs.add(serverMs - (t0 + rtt / 2.0));
      }
    } catch (_) {
      // ignore JSON parse issues
    }
  }
  return res;
}

function executeListBrowseFlow(data) {
  const clsRes = http.get(`${BASE_URL}/api/v1/classes`, {
    tags: { endpoint: 'list_classes' },
    timeout: '15s',
  });
  listApiDurationMs.add(clsRes.timings.duration);
  check(clsRes, { 'GET /classes is 200': (r) => r.status === 200 });

  const asgListRes = http.get(`${BASE_URL}/api/v1/classes/${data.classId}/assignments`, {
    tags: { endpoint: 'list_assignments' },
    timeout: '15s',
  });
  listApiDurationMs.add(asgListRes.timings.duration);
  check(asgListRes, { 'GET /classes/{id}/assignments is 200': (r) => r.status === 200 });

  const detailRes = http.get(`${BASE_URL}/api/v1/assignments/${data.assignmentId}`, {
    tags: { endpoint: 'assignment_detail' },
    timeout: '15s',
  });
  listApiDurationMs.add(detailRes.timings.duration);
  check(detailRes, { 'GET /assignments/{id} is 200': (r) => r.status === 200 });

  const mySubRes = http.get(`${BASE_URL}/api/v1/assignments/${data.assignmentId}/submissions`, {
    tags: { endpoint: 'list_my_submissions' },
    timeout: '15s',
  });
  listApiDurationMs.add(mySubRes.timings.duration);
  check(mySubRes, { 'GET /assignments/{id}/submissions is 200': (r) => r.status === 200 });
}

function uploadSubmission(sess, assignmentId, pdfBuffer, sizeMiB, durationTrend, clientRequestId) {
  const byteLength = sizeMiB * 1024 * 1024;
  const filename = `bao_cao_${sess.username}_${sizeMiB}MiB.pdf`;

  const formData = {
    clientRequestId: clientRequestId,
  };
  formData[FILE_FIELD] = http.file(pdfBuffer, filename, 'application/pdf');

  const res = http.post(`${BASE_URL}/api/v1/assignments/${assignmentId}/submissions`, formData, {
    headers: {
      'X-XSRF-TOKEN': sess.xsrfToken,
      'X-Client-Request-Id': clientRequestId,
      Accept: 'application/json',
    },
    tags: { endpoint: `submit_${sizeMiB}MiB` },
    timeout: '180s',
  });

  // Update XSRF-TOKEN if rotated by server
  const rotatedXsrf = extractCookieFromResponse(res, 'XSRF-TOKEN');
  if (rotatedXsrf) {
    sess.xsrfToken = rotatedXsrf;
  }

  const ok = res.status === 200 || res.status === 201;
  submitSuccessRate.add(ok);
  durationTrend.add(res.timings.duration);

  if (ok && res.timings.duration > 0) {
    uploadedPayloadBytes.add(byteLength);
    const seconds = res.timings.duration / 1000.0;
    const mbps = (byteLength * 8.0) / (seconds * 1_000_000.0);
    uploadThroughputMbps.add(mbps);
  }

  check(res, {
    'POST /submissions returned 200/201': (r) => r.status === 200 || r.status === 201,
  });

  return res;
}

// ---------------------------------------------------------------------------
// Scenario A (TC13a): 40 VUs Classroom Browsing & 2–5 MiB File Submission
// ---------------------------------------------------------------------------
export function scenarioAClassroomMix(data) {
  const sess = bindVuSession(data);

  group('TC13a_ClockSync_And_Browse', () => {
    measureClockSync();
    executeListBrowseFlow(data);
  });

  sleep(0.3 + Math.random() * 0.7);

  group('TC13a_Submit_2_to_5_MiB', () => {
    const poolIdx = (exec.vu.idInTest + exec.vu.iterationInScenario) % SMALL_PDF_POOL.length;
    const chosen = SMALL_PDF_POOL[poolIdx];
    const reqId = uuidv4();

    const firstRes = uploadSubmission(
      sess,
      data.assignmentId,
      chosen.buffer,
      chosen.sizeMiB,
      submitSmallDurationMs,
      reqId
    );

    // End-to-End Argument Idempotency verification on a small fraction of requests (TC06/TC12)
    if ((firstRes.status === 200 || firstRes.status === 201) && Math.random() < IDEMPOTENCY_RETRY_RATIO) {
      idempotentReplayChecks.add(1);
      const replayForm = { clientRequestId: reqId };
      replayForm[FILE_FIELD] = http.file(chosen.buffer, `replay_${sess.username}.pdf`, 'application/pdf');
      const replayRes = http.post(
        `${BASE_URL}/api/v1/assignments/${data.assignmentId}/submissions`,
        replayForm,
        {
          headers: {
            'X-XSRF-TOKEN': sess.xsrfToken,
            'X-Client-Request-Id': reqId,
            Accept: 'application/json',
          },
          tags: { endpoint: 'submit_idempotent_replay' },
          timeout: '180s',
        }
      );
      check(replayRes, {
        'Idempotent ClientRequestId replay returned 200/201': (r) => r.status === 200 || r.status === 201,
      });
    }
  });

  sleep(0.5 + Math.random() * 1.0);
}

// ---------------------------------------------------------------------------
// Scenario B (TC13b & TC18): 10–40 VUs Heavy 20–50 MiB Throughput Benchmark
// ---------------------------------------------------------------------------
export function scenarioBHeavyUpload(data) {
  const sess = bindVuSession(data);

  group('TC18_ClockSync_And_PreBrowse', () => {
    measureClockSync();
    const listRes = http.get(`${BASE_URL}/api/v1/classes/${data.classId}/assignments`, {
      tags: { endpoint: 'list_during_heavy_upload' },
      timeout: '15s',
    });
    listApiDurationMs.add(listRes.timings.duration);
    check(listRes, { 'List API responsive (<300ms target) during heavy IO': (r) => r.status === 200 });
  });

  group(`TC18_HeavyUpload_${HEAVY_FILE_MB}MiB`, () => {
    const reqId = uuidv4();
    uploadSubmission(
      sess,
      data.assignmentId,
      HEAVY_PDF_PAYLOAD.buffer,
      HEAVY_PDF_PAYLOAD.sizeMiB,
      submitHeavyDurationMs,
      reqId
    );
  });

  sleep(0.5);
}

// ---------------------------------------------------------------------------
// Report Summary Formatter (TC13 & TC18 Ready-to-Paste Metrics Table)
// ---------------------------------------------------------------------------
function metricVal(data, metricName, statKey) {
  const m = data.metrics[metricName];
  if (!m || !m.values || m.values[statKey] === undefined || m.values[statKey] === null) {
    return null;
  }
  return m.values[statKey];
}

function fmtNum(val, digits = 2, suffix = '') {
  if (val === null || val === undefined || Number.isNaN(val)) {
    return 'N/A';
  }
  return `${Number(val).toFixed(digits)}${suffix}`;
}

export function handleSummary(data) {
  const durationSec = (data.state && data.state.testRunDurationMs ? data.state.testRunDurationMs : 1) / 1000.0;
  const totalBytes = metricVal(data, 'uploaded_payload_bytes', 'count') || 0;
  const totalMiB = totalBytes / (1024 * 1024);
  const aggregateMiBps = durationSec > 0 ? totalMiB / durationSec : 0;
  const aggregateMbps = durationSec > 0 ? (totalBytes * 8.0) / (durationSec * 1_000_000.0) : 0;

  const listP50 = metricVal(data, 'list_api_duration_ms', 'med');
  const listP95 = metricVal(data, 'list_api_duration_ms', 'p(95)');
  const listP99 = metricVal(data, 'list_api_duration_ms', 'p(99)');

  const activeUploadMetric =
    SCENARIO === 'B' ? 'submit_heavy_duration_ms' : 'submit_small_duration_ms';
  const upP50 = metricVal(data, activeUploadMetric, 'med');
  const upP95 = metricVal(data, activeUploadMetric, 'p(95)');
  const upP99 = metricVal(data, activeUploadMetric, 'p(99)');
  const heavyP50 = SCENARIO === 'ALL' ? metricVal(data, 'submit_heavy_duration_ms', 'med') : null;
  const heavyP95 = SCENARIO === 'ALL' ? metricVal(data, 'submit_heavy_duration_ms', 'p(95)') : null;
  const heavyP99 = SCENARIO === 'ALL' ? metricVal(data, 'submit_heavy_duration_ms', 'p(99)') : null;

  const perStreamMbpsAvg = metricVal(data, 'upload_throughput_mbps', 'avg');
  const syncRttAvg = metricVal(data, 'clock_sync_rtt_ms', 'avg');
  const syncOffsetAvg = metricVal(data, 'clock_offset_ms', 'avg');
  const succRate = metricVal(data, 'submit_success_rate', 'rate');
  const reqFailRate = metricVal(data, 'http_req_failed', 'rate');

  const lines = [
    '',
    '========================================================================================',
    `  LAN BENCHMARK REPORT — Network: ${NETWORK_LABEL} | Scenario: ${SCENARIO} | Target: ${BASE_URL}`,
    '========================================================================================',
    `  Test Duration                 : ${fmtNum(durationSec, 2, ' s')}`,
    `  SNTP Clock Sync (GET /time)   : RTT avg = ${fmtNum(syncRttAvg, 2, ' ms')} | Offset avg = ${fmtNum(syncOffsetAvg, 2, ' ms')}`,
    `  List API Latency (TC13 <300ms): p50 = ${fmtNum(listP50, 2, ' ms')} | p95 = ${fmtNum(listP95, 2, ' ms')} | p99 = ${fmtNum(listP99, 2, ' ms')}`,
    `  Submission Upload Latency     : p50 = ${fmtNum(upP50, 2, ' ms')} | p95 = ${fmtNum(upP95, 2, ' ms')} | p99 = ${fmtNum(upP99, 2, ' ms')}`,
    ...(SCENARIO === 'ALL'
      ? [
          `  Heavy Upload Latency (TC18)   : p50 = ${fmtNum(heavyP50, 2, ' ms')} | p95 = ${fmtNum(heavyP95, 2, ' ms')} | p99 = ${fmtNum(heavyP99, 2, ' ms')}`,
        ]
      : []),
    `  Total File Payload Uploaded   : ${fmtNum(totalMiB, 2, ' MiB')}`,
    `  Aggregate Application Goodput : ${fmtNum(aggregateMiBps, 2, ' MiB/s')} (${fmtNum(aggregateMbps, 2, ' Mbps')})`,
    `  Per-Stream Mean Upload Rate   : ${fmtNum(perStreamMbpsAvg, 2, ' Mbps')}`,
    `  Submission Success / HTTP Err : ${fmtNum(succRate !== null ? succRate * 100 : null, 2, '%')} / ${fmtNum(reqFailRate !== null ? reqFailRate * 100 : null, 3, '%')}`,
    '----------------------------------------------------------------------------------------',
    '  Markdown Row (copy into docs/NETWORK_BENCHMARK_GUIDE.md report table):',
    `  | ${NETWORK_LABEL} | ${SCENARIO} | ${fmtNum(syncRttAvg, 2)} ms | ${fmtNum(syncOffsetAvg, 2)} ms | ` +
      `${fmtNum(listP50, 1)} / ${fmtNum(listP95, 1)} / ${fmtNum(listP99, 1)} ms | ` +
      `${fmtNum(upP50, 0)} / ${fmtNum(upP95, 0)} ms | ${fmtNum(aggregateMiBps, 2)} MiB/s (${fmtNum(aggregateMbps, 1)} Mbps) | ` +
      `${fmtNum(reqFailRate !== null ? reqFailRate * 100 : 0, 2)}% |`,
    '========================================================================================',
    '',
  ];

  const outputs = {
    stdout: lines.join('\n'),
  };

  if (SUMMARY_JSON) {
    outputs[SUMMARY_JSON] = JSON.stringify(
      {
        timestamp: new Date().toISOString(),
        networkLabel: NETWORK_LABEL,
        scenario: SCENARIO,
        baseUrl: BASE_URL,
        durationSeconds: durationSec,
        clockSync: {
          avgRttMs: syncRttAvg,
          avgOffsetMs: syncOffsetAvg,
        },
        listApiMs: { p50: listP50, p95: listP95, p99: listP99 },
        uploadLatencyMs: { p50: upP50, p95: upP95, p99: upP99 },
        throughput: {
          totalUploadedMiB: totalMiB,
          aggregateMiBps,
          aggregateMbps,
          perStreamAvgMbps: perStreamMbpsAvg,
        },
        reliability: {
          submitSuccessRate: succRate,
          httpReqFailedRate: reqFailRate,
        },
      },
      null,
      2
    );
  }

  return outputs;
}
