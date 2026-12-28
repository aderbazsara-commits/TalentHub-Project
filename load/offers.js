// Test de charge en lecture : liste publique des offres
import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
  stages: [
    { duration: '30s', target: 50 },
    { duration: '1m', target: 50 },
    { duration: '10s', target: 0 }
  ],
  thresholds: {
    http_req_duration: ['p(95)<800'],
    http_req_failed: ['rate<0.01']
  }
};

export default function () {
  const response = http.get('http://host.docker.internal:3001/api/v1/offers');
  check(response, { 'statut 200': r => r.status === 200 });
  sleep(1);
}
