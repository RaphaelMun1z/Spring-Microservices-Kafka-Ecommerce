import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const sequential = (__ENV.MODE || 'cycle') === 'cycle';
const distribution = new Counter('pod_responses');
const cycle = [];
export const options = {
  scenarios: { experiment: sequential
    ? { executor: 'shared-iterations', vus: 1, iterations: 30 }
    : { executor: 'constant-arrival-rate', rate: 20, timeUnit: '1s',
        duration: __ENV.DURATION || '60s', preAllocatedVUs: 20, maxVUs: 20 } },
  thresholds: { checks: ['rate==1'], http_req_failed: ['rate==0'],
    ...(sequential ? {} : { dropped_iterations: ['count==0'] }) },
};

export default function () {
  const res = http.get((__ENV.BASE_URL || 'http://127.0.0.1:8765') + '/api/orders/instance');
  const pod = res.body && res.body.trim();
  const valid = check(res, { 'Order Pod identificado': () => res.status === 200 && /^order-service-[a-z0-9-]+$/.test(pod) });
  if (valid) distribution.add(1, { pod });
  if (sequential) {
    console.log(String(__ITER + 1) + ' ' + pod);
    if (__ITER < 3) cycle.push(pod);
    check(pod, { 'ciclo de tres Pods': () => valid && new Set(cycle).size === Math.min(__ITER + 1, 3) && pod === cycle[__ITER % 3] });
  }
}
