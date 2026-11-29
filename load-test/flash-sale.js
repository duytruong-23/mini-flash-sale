// k6 load test: 1000 buyers, each sending one POST /orders at the same moment, for a stock of 100.
//
//   k6 run load-test/flash-sale.js
//   docker run --rm -v "$PWD:/work" -w /work -e BASE_URL=http://host.docker.internal:8080 \
//       grafana/k6 run load-test/flash-sale.js
//
// Every run uses a fresh productId (GAPS G3), so runs don't interfere through Postgres or Redis.
// The productId and counts are written to load-test/last-run.json for scripts/verify.sh.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';
const STOCK = Number(__ENV.STOCK || 100);
const BUYERS = Number(__ENV.BUYERS || 1000);
const CONNECT_ATTEMPTS = 5;

const accepted = new Counter('orders_accepted');                   // 202
const soldOut = new Counter('orders_sold_out');                    // 409 SOLD_OUT
const alreadyPurchased = new Counter('orders_already_purchased');  // 409 ALREADY_PURCHASED
const rateLimited = new Counter('orders_rate_limited');            // 429 (0 here: one request per user, GAPS G8)
const other = new Counter('orders_other');                         // anything else, incl. never connected
const connectRetries = new Counter('connect_retries');             // refused connects that were retried

// 201 (setup) and 202 / 409 / 429 (business outcomes) are not HTTP failures.
http.setResponseCallback(http.expectedStatuses(201, 202, 409, 429));

export const options = {
    scenarios: {
        flash_sale: {
            executor: 'per-vu-iterations',
            vus: BUYERS,
            iterations: 1,
            maxDuration: '2m',
        },
    },
    // Judged on each buyer's final outcome, not on individual TCP attempts (see placeOrder).
    thresholds: {
        orders_accepted: [`count==${STOCK}`],
        orders_other: ['count==0'],
        checks: ['rate==1'],
        // Latency of completed requests only (refused connects would pull it towards 0).
        // The threshold also makes this sub-metric available to handleSummary.
        'http_req_duration{expected_response:true}': ['p(95)<5000'],
    },
};

export function setup() {
    const productId = __ENV.PRODUCT_ID || `flash-${Date.now()}`;
    const res = http.post(`${BASE_URL}/admin/sales`, JSON.stringify({ productId, stock: STOCK }),
        { headers: { 'Content-Type': 'application/json' } });
    if (res.status !== 201) {
        throw new Error(`POST /admin/sales returned ${res.status}: ${res.body}`);
    }
    console.log(`Sale created: productId=${productId} stock=${STOCK}`);
    return { productId };
}

export default function (data) {
    // One unique user per VU; the productId suffix keeps userIds unique across runs (rate limit, uq_user_product).
    const userId = `u${__VU}-${data.productId}`;
    const res = placeOrder(userId, data.productId);

    const code = res.status === 409 ? res.json('code') : null;
    if (res.status === 202) accepted.add(1);
    else if (code === 'SOLD_OUT') soldOut.add(1);
    else if (code === 'ALREADY_PURCHASED') alreadyPurchased.add(1);
    else if (res.status === 429) rateLimited.add(1);
    else other.add(1);

    check(res, { 'status is 202, 409 or 429': (r) => [202, 409, 429].includes(r.status) });
}

/**
 * 1000 connects in the same millisecond can overflow the listen queue (seen with Docker Desktop forwarding
 * to a Windows host, even with Tomcat accept-count 1000), and the overflow is refused.
 * A refused connection never reached the app, so retrying it is safe and is what real clients do.
 * Each retry is counted in connect_retries and reported.
 */
function placeOrder(userId, productId) {
    let res;
    for (let attempt = 1; attempt <= CONNECT_ATTEMPTS; attempt++) {
        res = http.post(`${BASE_URL}/orders`, JSON.stringify({ userId, productId }),
            { headers: { 'Content-Type': 'application/json' } });
        if (res.status !== 0 || !String(res.error).includes('connection refused')) {
            return res;
        }
        if (attempt < CONNECT_ATTEMPTS) {
            connectRetries.add(1);
            sleep(0.05 * attempt + Math.random() * 0.05);
        }
    }
    return res;
}

export function handleSummary(data) {
    const count = (name) => (data.metrics[name] ? data.metrics[name].values.count : 0);
    const duration = data.metrics['http_req_duration{expected_response:true}'].values;
    const result = {
        productId: data.setup_data.productId,
        stock: STOCK,
        buyers: BUYERS,
        accepted202: count('orders_accepted'),
        soldOut409: count('orders_sold_out'),
        alreadyPurchased409: count('orders_already_purchased'),
        rateLimited429: count('orders_rate_limited'),
        other: count('orders_other'),
        connectRetries: count('connect_retries'),
        httpReqDurationMs: {
            avg: round(duration.avg), med: round(duration.med),
            p90: round(duration['p(90)']), p95: round(duration['p(95)']), max: round(duration.max),
        },
        testDurationMs: round(data.state.testRunDurationMs),
        thresholdsPassed: Object.values(data.metrics).every((m) =>
            !m.thresholds || Object.values(m.thresholds).every((t) => t.ok)),
    };

    const text = [
        '',
        `Flash sale load test — productId=${result.productId}`,
        `  buyers ${BUYERS}, stock ${STOCK}, duration ${result.testDurationMs} ms`,
        `  202 accepted          ${result.accepted202}`,
        `  409 SOLD_OUT          ${result.soldOut409}`,
        `  409 ALREADY_PURCHASED ${result.alreadyPurchased409}`,
        `  429 RATE_LIMITED      ${result.rateLimited429}`,
        `  other                 ${result.other}`,
        `  connect retries       ${result.connectRetries}`,
        `  latency ms: avg ${result.httpReqDurationMs.avg}, med ${result.httpReqDurationMs.med}, ` +
            `p90 ${result.httpReqDurationMs.p90}, p95 ${result.httpReqDurationMs.p95}, max ${result.httpReqDurationMs.max}`,
        `  thresholds ${result.thresholdsPassed ? 'PASSED' : 'FAILED'}`,
        '',
        `Next: ./scripts/verify.sh ${result.productId}`,
        '',
    ].join('\n');

    return {
        stdout: text,
        'load-test/last-run.json': JSON.stringify(result, null, 2),
    };
}

function round(n) {
    return Math.round(n * 10) / 10;
}
