import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8765';

export const options = {
    stages: [
        { duration: '1m', target: 30 },
        { duration: '1m', target: 60 },
        { duration: '1m', target: 100 },
        { duration: '3m', target: 100 },
        { duration: '1m', target: 0 }
    ],

    thresholds: {
        http_req_failed: [
            {
                threshold: 'rate<0.10',
                abortOnFail: true,
                delayAbortEval: '30s'
            }
        ],
        checks: ['rate>0.90']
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
}