import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8765';

export const options = {
    stages: [
        { duration: '30s', target: 20 },
        { duration: '2m', target: 20 },
        { duration: '30s', target: 0 }
    ],

    thresholds: {
        http_req_failed: ['rate<0.01'],
        http_req_duration: ['p(95)<500'],
        checks: ['rate>0.99']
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
            [`${endpoint} - status 200`]: (res) => res.status === 200
        });
    }

    sleep(1);
}