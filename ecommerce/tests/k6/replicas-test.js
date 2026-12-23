import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const baseUrl = (__ENV.BASE_URL || 'http://127.0.0.1:8765').replace(/\/$/, '');
const distribution = __ENV.MODE === 'distribution';
const allowFailures = __ENV.ALLOW_FAILURES === '1';
const podResponses = new Counter('pod_responses');

export const options = {
    scenarios: {
        experiment: distribution
            ? { executor: 'shared-iterations', vus: 20, iterations: 400 }
            : {
                executor: 'constant-arrival-rate',
                rate: 20,
                timeUnit: '1s',
                duration: __ENV.DURATION || '60s',
                preAllocatedVUs: 20,
                maxVUs: 20
            }
    },
    noConnectionReuse: distribution,
    thresholds: allowFailures ? {} : {
        checks: ['rate==1'],
        http_req_failed: ['rate==0'],
        ...(distribution ? {} : { dropped_iterations: ['count==0'] })
    }
};

export default function () {
    const response = http.get(`${baseUrl}/api/orders/instance`);
    const pod = response.body && response.body.trim();
    const valid = check(response, {
        'Order Pod identificado': () => response.status === 200 &&
            /^order-service-[a-z0-9-]+$/.test(pod)
    });
    if (valid) {
        podResponses.add(1, { pod });
    }
}
