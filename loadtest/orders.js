import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const BASE = __ENV.BASE || 'http://host.docker.internal:8081';
const RATE = parseInt(__ENV.RATE || '100');
const DURATION = __ENV.DURATION || '60s';
const PRODUCTS = parseInt(__ENV.PRODUCTS || '50');
const CUSTOMERS = parseInt(__ENV.CUSTOMERS || '200');
const RUN = __ENV.RUN_ID || `${Date.now()}`;

const accepted = new Counter('orders_accepted');

export const options = {
  scenarios: {
    checkout: {
      executor: 'constant-arrival-rate',
      rate: RATE,
      timeUnit: '1s',
      duration: DURATION,
      preAllocatedVUs: Math.max(50, RATE),
      maxVUs: Math.max(200, RATE * 4),
    },
  },
  summaryTrendStats: ['avg', 'p(50)', 'p(95)', 'p(99)', 'max'],
};

function pick(n) {
  return Math.floor(Math.random() * n);
}

export default function () {
  const lines = 1 + pick(3);
  const used = new Set();
  const items = [];
  while (items.length < lines) {
    const p = pick(PRODUCTS);
    if (used.has(p)) continue;
    used.add(p);
    items.push({ productId: `p${p}`, quantity: 1 + pick(3), unitPricePaise: 1000 + p * 100 });
  }
  const body = JSON.stringify({ customerId: `c${pick(CUSTOMERS)}`, items });
  const res = http.post(`${BASE}/orders`, body, {
    headers: { 'Content-Type': 'application/json', 'Idempotency-Key': `${RUN}-${__VU}-${__ITER}` },
    timeout: '10s',
  });
  if (check(res, { 'order accepted (201)': (r) => r.status === 201 })) {
    accepted.add(1);
  }
}
