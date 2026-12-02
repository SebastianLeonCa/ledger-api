// Prueba de carga: 50 usuarios virtuales durante 2 minutos.
//
// Cada VU hace login UNA vez (como una app real) y luego repite: consultar saldo + transferir
// a otra cuenta con una Idempotency-Key única. El login (BCrypt cost 12) se mide aparte con el
// tag name=login para que no domine la latencia de los pagos.
//
// Uso (con `docker compose up` corriendo):
//   k6 run -e LABEL=baseline load-tests/transfers.js
// Variables: BASE_URL (default http://localhost:8080), VUS (50), DURATION (2m), LABEL.
import http from 'k6/http';
import { check, fail } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const VUS = parseInt(__ENV.VUS || '50', 10);
const PASSWORD = 'load test password 123';
const JSON_HEADERS = { 'Content-Type': 'application/json' };

export const options = {
  scenarios: {
    payments: {
      executor: 'constant-vus',
      vus: VUS,
      duration: __ENV.DURATION || '2m',
    },
  },
  setupTimeout: '180s',
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  thresholds: {
    // Meta del sprint 5: p95 < 200 ms en transferencias y menos de 1% de errores.
    'http_req_duration{name:transfer}': ['p(95)<200'],
    // No son metas: k6 solo reporta la latencia por endpoint si tiene un threshold (max>=0 siempre pasa).
    'http_req_duration{name:balance}': ['max>=0'],
    'http_req_duration{name:login}': ['max>=0'],
    http_req_failed: ['rate<0.01'],
  },
};

// Crea un usuario por VU con una cuenta en PEN y fondos suficientes para toda la prueba.
export function setup() {
  const runId = `${Date.now()}`;
  const users = [];
  for (let i = 0; i < VUS; i++) {
    const email = `load-${runId}-${i}@example.com`;
    const body = JSON.stringify({ email, password: PASSWORD });
    expectStatus(http.post(`${BASE_URL}/api/v1/auth/register`, body, { headers: JSON_HEADERS }), 201, 'register');
    const token = expectStatus(
      http.post(`${BASE_URL}/api/v1/auth/login`, body, { headers: JSON_HEADERS }), 200, 'setup login',
    ).json('accessToken');
    const auth = { headers: { ...JSON_HEADERS, Authorization: `Bearer ${token}` } };
    const accountId = expectStatus(
      http.post(`${BASE_URL}/api/v1/accounts`, JSON.stringify({ currency: 'PEN' }), auth), 201, 'open account',
    ).json('id');
    const funding = { headers: { ...auth.headers, 'Idempotency-Key': `seed-${runId}-${i}` } };
    expectStatus(
      http.post(`${BASE_URL}/api/v1/accounts/${accountId}/deposits`,
        JSON.stringify({ amount: 100000000, currency: 'PEN' }), funding),
      201, 'deposit');
    users.push({ email, accountId });
  }
  return { users, runId };
}

let session = null; // estado por VU: cada VU es un JS runtime aislado

export default function (data) {
  const me = data.users[(__VU - 1) % data.users.length];
  if (session === null) {
    const res = http.post(`${BASE_URL}/api/v1/auth/login`,
      JSON.stringify({ email: me.email, password: PASSWORD }),
      { headers: JSON_HEADERS, tags: { name: 'login' } });
    check(res, { 'login 200': (r) => r.status === 200 });
    session = { Authorization: `Bearer ${res.json('accessToken')}` };
  }

  const balance = http.get(`${BASE_URL}/api/v1/accounts/${me.accountId}`,
    { headers: session, tags: { name: 'balance' } });
  check(balance, { 'balance 200': (r) => r.status === 200 });

  // Destino aleatorio distinto de la propia cuenta; monto chico (bajo el umbral de step-up).
  // Se compara por id: k6 entrega `data` como copia, así que comparar objetos no sirve.
  let target = me;
  while (target.accountId === me.accountId) {
    target = data.users[Math.floor(Math.random() * data.users.length)];
  }
  const transfer = http.post(`${BASE_URL}/api/v1/transfers`,
    JSON.stringify({ fromAccountId: me.accountId, toAccountId: target.accountId,
      amount: 1 + Math.floor(Math.random() * 100), currency: 'PEN' }),
    { headers: { ...session, ...JSON_HEADERS,
      'Idempotency-Key': `${data.runId}-${__VU}-${__ITER}` }, tags: { name: 'transfer' } });
  const ok = check(transfer, { 'transfer 201': (r) => r.status === 201 });
  if (!ok && __ENV.DEBUG && __ITER < 50) {
    console.warn(`transfer ${transfer.status}: ${transfer.body}`);
  }
}

export function handleSummary(data) {
  const label = __ENV.LABEL || 'run';
  return {
    [`load-tests/results/${label}.json`]: JSON.stringify(data, null, 2),
    stdout: textSummary(data, label),
  };
}

function textSummary(data, label) {
  const m = data.metrics;
  const trend = (name) => {
    const v = m[name] && m[name].values;
    return v ? `p50=${v.med.toFixed(1)} p95=${v['p(95)'].toFixed(1)} p99=${v['p(99)'].toFixed(1)} ms` : 'n/a';
  };
  const thresholds = Object.entries(m)
    .filter(([, metric]) => metric.thresholds)
    .map(([name, metric]) => `${name}: ${Object.values(metric.thresholds).every((t) => t.ok) ? 'OK' : 'FAILED'}`);
  return [
    `\n== ${label} ==`,
    `requests: ${m.http_reqs.values.count} (${m.http_reqs.values.rate.toFixed(1)} req/s)`,
    `transfers: ${m['http_req_duration{name:transfer}'] ? trend('http_req_duration{name:transfer}') : 'n/a'}`,
    `iterations: ${m.iterations.values.count} (${m.iterations.values.rate.toFixed(1)}/s)`,
    `error rate: ${(m.http_req_failed.values.rate * 100).toFixed(3)}%`,
    `thresholds: ${thresholds.join(', ')}`,
    '',
  ].join('\n');
}

function expectStatus(res, status, what) {
  if (res.status !== status) {
    fail(`${what}: expected ${status} but got ${res.status}: ${res.body}`);
  }
  return res;
}
