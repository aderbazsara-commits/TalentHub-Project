import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE = __ENV.BASE_URL || 'http://localhost:3001';

export const options = {
  scenarios: {
    browse_offers: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '30s', target: 30 },
        { duration: '1m', target: 50 },
        { duration: '30s', target: 0 },
      ],
      exec: 'browse',
    },
    spike_applications: {
      executor: 'constant-arrival-rate',
      rate: 50, // 50 req/s = 3 000 candidatures / minute (objectif cahier des charges)
      timeUnit: '1s',
      duration: '20s',
      preAllocatedVUs: 40,
      maxVUs: 100,
      exec: 'checkFeed',
    },
  },
  thresholds: {
    http_req_duration: ['p(95)<800'],
    http_req_failed: ['rate<0.01'],
  },
};

export function browse() {
  const res = http.get(`${BASE}/api/v1/offers`);
  check(res, {
    'offers 200': (r) => r.status === 200,
    'fast < 800ms': (r) => r.timings.duration < 800,
  });
  sleep(0.5);
}

export function checkFeed() {
  const res = http.get(`${BASE}/api/v1/feed/offers.json`);
  check(res, { 'feed 200': (r) => r.status === 200 });
}
