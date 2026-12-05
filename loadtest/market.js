import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import { SharedArray } from 'k6/data';

const MARKET = __ENV.MARKET || 'http://host.docker.internal:8081';
const ITEMS = __ENV.ITEMS || 'http://host.docker.internal:8082';
const RATE = parseInt(__ENV.RATE || '50');
const DURATION = __ENV.DURATION || '60s';
const TYPES = parseInt(__ENV.TYPES || '10');
const RUN = __ENV.RUN_ID || `${Date.now()}`;

http.setResponseCallback(http.expectedStatuses(200, 201, 202, 409));

const players = new SharedArray('players', () => JSON.parse(open('/scripts/.run/players.json')));

const listings = new Counter('listings_placed');
const bids = new Counter('bids_placed');
const replays = new Counter('double_submits_replayed');
const dupeAttempts = new Counter('dupe_attempts');
const cancels = new Counter('cancels_accepted');

export const options = {
  scenarios: {
    market: {
      executor: 'constant-arrival-rate',
      rate: RATE,
      timeUnit: '1s',
      duration: DURATION,
      preAllocatedVUs: Math.max(50, RATE),
      maxVUs: Math.max(200, RATE * 4),
    },
  },
  summaryTrendStats: ['avg', 'p(50)', 'p(95)', 'p(99)', 'max'],
  thresholds: {
    'http_req_duration{name:listing}': ['p(99)<5000'],
    'http_req_duration{name:buy-order}': ['p(99)<5000'],
    'http_req_duration{name:inventory}': ['p(99)<5000'],
    'http_req_duration{name:cancel}': ['p(99)<5000'],
  },
};

const mine = [];

function pick(n) {
  return Math.floor(Math.random() * n);
}

function priceFor(type) {
  const ref = 1000 * (parseInt(type.split('-')[1]) + 1);
  return Math.round(ref * (0.8 + Math.random() * 0.4));
}

function headers(player, key) {
  const h = { 'Content-Type': 'application/json', Authorization: `Bearer ${player.token}` };
  if (key) h['Idempotency-Key'] = key;
  return h;
}

function placed(res) {
  return res.status === 201 || res.status === 200;
}

function sell(player) {
  const inv = http.get(`${ITEMS}/players/${player.id}/items`, { headers: headers(player), tags: { name: 'inventory' } });
  if (!check(inv, { 'inventory 200': (r) => r.status === 200 })) return;
  const owned = inv.json().filter((i) => i.state === 'OWNED');
  if (owned.length === 0) return buy(player);
  const item = owned[pick(owned.length)];
  const body = JSON.stringify({ itemId: item.itemId, price: priceFor(item.typeId) });
  const key = `${RUN}-${__VU}-${__ITER}`;
  const params = { headers: headers(player, key), tags: { name: 'listing' } };

  if (Math.random() < 0.05) {
    // Two different keys for one item at the same moment: the escrow must let at most one listing open.
    dupeAttempts.add(1);
    const [a, b] = http.batch([
      ['POST', `${MARKET}/listings`, body, params],
      ['POST', `${MARKET}/listings`, body, { headers: headers(player, `${key}-dupe`), tags: { name: 'listing' } }],
    ]);
    check(a, { 'listing accepted': placed });
    check(b, { 'listing accepted': placed });
    return;
  }
  const res = http.post(`${MARKET}/listings`, body, params);
  if (check(res, { 'listing accepted': placed })) {
    listings.add(1);
    mine.push({ kind: 'listings', id: res.json('listingId'), player });
    if (Math.random() < 0.05) {
      const again = http.post(`${MARKET}/listings`, body, params);
      if (check(again, { 'double submit replayed': (r) => r.status === 200 && r.json('listingId') === res.json('listingId') })) {
        replays.add(1);
      }
    }
  }
}

function buy(player) {
  const type = `type-${pick(TYPES)}`;
  const body = JSON.stringify({ itemType: type, maxPrice: priceFor(type) });
  const res = http.post(`${MARKET}/buy-orders`, body, {
    headers: headers(player, `${RUN}-${__VU}-${__ITER}`),
    tags: { name: 'buy-order' },
  });
  if (check(res, { 'bid accepted': placed })) {
    bids.add(1);
    mine.push({ kind: 'buy-orders', id: res.json('buyOrderId'), player });
  }
}

function cancel() {
  if (mine.length === 0) return;
  const [order] = mine.splice(pick(mine.length), 1);
  const res = http.del(`${MARKET}/${order.kind}/${order.id}`, null, {
    headers: headers(order.player),
    tags: { name: 'cancel' },
  });
  if (check(res, { 'cancel 202 or 409': (r) => r.status === 202 || r.status === 409 }) && res.status === 202) {
    cancels.add(1);
  }
}

export default function () {
  const player = players[pick(players.length)];
  const r = Math.random();
  if (r < 0.45) sell(player);
  else if (r < 0.9) buy(player);
  else cancel();
}
