import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8765';

export const options = {
    stages: [
        { duration: '30s', target: 10 },
        { duration: '1m', target: 20 },
        { duration: '2m', target: 20 },
        { duration: '30s', target: 0 }
    ],

    thresholds: {
        http_req_failed: ['rate<0.01'],
        http_req_duration: ['p(95)<1000'],
        checks: ['rate>0.99']
    }
};

export default function () {
    const payload = JSON.stringify({
        items: [
            {
                productId: 'PROD-001',
                quantity: 2
            },
            {
                productId: 'PROD-002',
                quantity: 1
            }
        ],
        paymentMethod: 'PIX'
    });

    const params = {
        headers: {
            'Content-Type': 'application/json'
        }
    };

    const response = http.post(
        `${BASE_URL}/api/orders`,
        payload,
        params
    );

    check(response, {
        'Pedido criado - status 201': (res) => res.status === 201,
        'Resposta válida': (res) =>
            res.body !== null && res.body.length > 0
    });

    sleep(1);
}