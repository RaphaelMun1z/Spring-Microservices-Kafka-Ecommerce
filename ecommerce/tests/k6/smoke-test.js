import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8765';

export const options = {
    vus: 1,
    duration: '30s',

    thresholds: {
        http_req_failed: ['rate==0'],
        http_req_duration: ['p(95)<1000'],
        checks: ['rate==1']
    }
};

export default function () {
    const endpoints = [
        '/api/gateway/instance',
        '/api/orders/instance',
        '/api/inventory/instance',
        '/api/payments/instance'
    ];

    for (const endpoint of endpoints) {
        const response = http.get(`${BASE_URL}${endpoint}`);

        check(response, {
            [`${endpoint} - status 200`]: (res) => res.status === 200,
            [`${endpoint} - resposta válida`]: (res) =>
                res.body !== null && res.body.length > 0
        });
    }

    sleep(1);
}