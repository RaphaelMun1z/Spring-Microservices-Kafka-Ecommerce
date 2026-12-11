/**
 * Executa requisições HTTP GET no Order Service.
 *
 * Modo cycle:
 *     Executa 30 requisições sequenciais para validar
 *     o Round Robin entre três réplicas.
 *
 * Modo load:
 *     Executa 20 requisições por segundo para medir
 *     o desempenho do serviço.
 *
 * ALLOW_FAILURES=1:
 *     Permite registrar erros HTTP e iterações descartadas
 *     sem reprovar automaticamente o teste de falha.
 */

import http from 'k6/http';
import {check} from 'k6';
import {Counter} from 'k6/metrics';


// ============================================================
// CONFIGURAÇÕES
// ============================================================

const baseUrl = (
    __ENV.BASE_URL || 'http://127.0.0.1:8765'
).replace(/\/$/, '');

const isSequential = (__ENV.MODE || 'cycle') === 'cycle';

const allowFailures =
    !isSequential && __ENV.ALLOW_FAILURES === '1';

// Contabiliza as respostas de cada Pod.
const podResponses = new Counter('pod_responses');

// Armazena a sequência inicial do Round Robin.
const cycle = [];


// ============================================================
// CENÁRIOS E CRITÉRIOS DE APROVAÇÃO
// ============================================================

export const options = {

    scenarios: {

        experiment: isSequential
            ? {
                // Round Robin
                executor: 'shared-iterations',
                vus: 1,
                iterations: 30
            }
            : {
                // Desempenho e tolerância a falhas
                executor: 'constant-arrival-rate',
                rate: 20,
                timeUnit: '1s',
                duration: __ENV.DURATION || '60s',
                preAllocatedVUs: 20,
                maxVUs: 20
            }
    },

    thresholds: {

        ...(allowFailures ? {} : {
            checks: ['rate==1'],
            http_req_failed: ['rate==0']
        }),

        ...(isSequential || allowFailures ? {} : {
            dropped_iterations: ['count==0']
        })
    }
};


// ============================================================
// VALIDAÇÃO DO ROUND ROBIN
// ============================================================

function validateRoundRobin(pod, valid) {

    // Define a sequência esperada a partir das três
    // primeiras respostas.
    if (__ITER < 3) {
        cycle.push(pod);
    }

    console.log(`${__ITER + 1} ${pod}`);

    check(pod, {
        'ciclo de tres Pods': () =>
            valid &&
            new Set(cycle).size === Math.min(__ITER + 1, 3) &&
            pod === cycle[__ITER % 3]
    });
}


// ============================================================
// EXECUÇÃO DAS REQUISIÇÕES
// ============================================================

export default function () {

    const response = http.get(
        `${baseUrl}/api/orders/instance`
    );

    // Identifica o Pod responsável pela resposta.
    const pod = response.body && response.body.trim();

    // Valida o status HTTP e o nome da instância.
    const valid = check(response, {
        'Order Pod identificado': () =>
            response.status === 200 &&
            /^order-service-[a-z0-9-]+$/.test(pod)
    });

    // Registra a distribuição das respostas válidas.
    if (valid) {
        podResponses.add(1, {pod});
    }

    // Valida a sequência no modo Round Robin.
    if (isSequential) {
        validateRoundRobin(pod, valid);
    }
}