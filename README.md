# Mini Flash Sale

A minimal flash-sale backend: **one product, limited stock, many buyers at the same moment**.

- Never sells more than the stock, even under heavy concurrency.
- Each user can buy a product only once.
- Orders are processed asynchronously through Kafka by idempotent consumers, with retry and a dead-letter topic.

Spring Boot 4.1 · Java 25 · Redis 7 · Kafka 3.8 (KRaft) · Postgres 16 · Testcontainers · k6.
Plan and progress: [documents/PLAN.md](documents/PLAN.md), [documents/PROGRESS.md](documents/PROGRESS.md), known gaps: [documents/GAPS.md](documents/GAPS.md).

## Architecture

```
Client ──POST /orders──▶ OrderController ─▶ OrderService
                                             │
                                             ├─ 1. Rate limit           Redis INCR + EXPIRE (5 req/min/user)
                                             ├─ 2. Reserve stock        Redis Lua: check stock + check buyer
                                             │                          + DECR + SADD, atomically
                                             ├─ 3. Publish event        Kafka `orders.created`, key = userId,
                                             │                          wait for ack (acks=all)
                                             │     publish failed  ──▶  release stock (Lua: SREM + INCR) → 503
                                             └─ 4. 202 Accepted {orderId}

Kafka `orders.created` (3 partitions)
   ├─▶ OrderPersistenceConsumer   group order-service
   │      Redis SET NX (dedup) → INSERT Postgres (unique order_id) → manual ack
   └─▶ NotificationConsumer       group notification-service
          "send email" (log) → on failure: 3 retries, 1 s apart → `orders.created.DLT`
                                                                     └─▶ DltLoggingConsumer (WARN)
```

Everything runs in one Spring Boot application; the two consumers are separate consumer groups.

| Redis key                   | Type          | Meaning                                  |
| --------------------------- | ------------- | ---------------------------------------- |
| `sale:{productId}:stock`    | string (int)  | remaining stock (**source of truth**)    |
| `sale:{productId}:buyers`   | set           | users who reserved a unit                |
| `rl:{userId}:{epochMinute}` | int, TTL 60 s | fixed-window rate-limit counter          |
| `processed:order:{orderId}` | string, 24 h  | dedup fast path of the order consumer    |

## How to run

**Prerequisites:** JDK 25, Docker. For the load test, k6 natively or the `grafana/k6` Docker image.

```bash
# 1. Infrastructure: Kafka + Kafka UI, Redis + RedisInsight, Postgres
docker compose -f infra/docker-compose.yml up -d --wait

# 2. Application (http://localhost:8080)
./mvnw spring-boot:run
```

- `JAVA_HOME` must point to a JDK 25 when running `./mvnw`.
- If port 6379 is taken, set `REDIS_PORT` (e.g. `REDIS_PORT=6380`) for **both** commands.
- If the IDE also compiles the project (e.g. an Eclipse-based Java language server), use `./mvnw clean spring-boot:run`.
  That compiler skips Lombok and can leave broken classes in `target/`.
- UIs: Kafka UI http://localhost:8081, RedisInsight http://localhost:5540, health http://localhost:8080/actuator/health.

```bash
curl -X POST localhost:8080/admin/sales -H 'Content-Type: application/json' -d '{"productId":"p1","stock":10}'
curl -X POST localhost:8080/orders      -H 'Content-Type: application/json' -d '{"userId":"alice","productId":"p1"}'
curl "localhost:8080/orders?userId=alice"
curl localhost:8080/admin/stats/p1
```

**Tests** (Testcontainers starts Postgres, Redis and Kafka itself; only Docker is needed):

```bash
./mvnw test
```

## API

| Method | Path                          | Description                                          | Responses                                                                                         |
| ------ | ----------------------------- | ---------------------------------------------------- | ------------------------------------------------------------------------------------------------- |
| POST   | `/admin/sales`                | `{productId, stock}`: set stock, clear buyers        | 201                                                                                               |
| POST   | `/orders`                     | `{userId, productId}`                                | 202 `{orderId}` · 409 `SOLD_OUT` · 409 `ALREADY_PURCHASED` · 404 `SALE_NOT_FOUND` · 429 `RATE_LIMITED` · 503 `ORDER_NOT_PUBLISHED` |
| GET    | `/products/{productId}/stock` | remaining stock (Redis)                              | 200 `{productId, remaining}` · 404                                                                 |
| GET    | `/orders?userId=`             | persisted orders of a user (Postgres), newest first  | 200 list                                                                                          |
| GET    | `/admin/stats/{productId}`    | `remaining` (Redis), `buyers` (SCARD), `ordersInDb`  | 200 · 404                                                                                         |

Errors are RFC 7807 `ProblemDetail` (`application/problem+json`) with a `code` property, e.g.
`{"status":409,"title":"Sold out","detail":"Product p1 is sold out","code":"SOLD_OUT"}`.
A 202 means "accepted": the order row appears in `GET /orders` once the consumer has written it (milliseconds).

## Concepts applied

| Concept                          | Where                                                                                       |
| -------------------------------- | ------------------------------------------------------------------------------------------- |
| Atomic check-and-act             | `reserve_stock.lua`: stock check, buyer check, DECR and SADD in one Redis script            |
| One purchase per user            | Redis buyers set (fast) + Postgres `UNIQUE (user_id, product_id)`                            |
| Fixed-window rate limiting       | `RateLimiter`: `INCR rl:{user}:{minute}`, `EXPIRE` on first hit                               |
| Compensation                     | publish failed → `release_stock.lua` gives the unit back (idempotent) → 503                  |
| Reliable producer                | `acks=all`, `enable.idempotence=true`, synchronous `send().get(timeout)`, `max.block.ms` cap |
| Ordering per user                | message key = `userId` → same partition                                                      |
| At-least-once consumption        | `AckMode.MANUAL`: offset committed only after the row is written                             |
| Idempotent consumer              | Redis `SET NX processed:order:{id}` + `UNIQUE order_id`; duplicates are logged and acked     |
| Independent consumers            | two consumer groups on one topic, each with its own offsets and error handling              |
| Retry + dead-letter topic        | `DefaultErrorHandler` + `FixedBackOff(1s, 3)` + `DeadLetterPublishingRecoverer`             |
| Problem details                  | `GlobalExceptionHandler` → RFC 7807                                                          |
| Integration tests with real infra| Testcontainers (Postgres, Redis, Kafka), one shared Spring context                           |
| Load test + invariant check      | k6 (1000 buyers) + `scripts/verify.sh`                                                       |

## Why a failing notification does not affect order persistence

Every `OrderCreatedEvent` on `orders.created` is read by two consumers in **different consumer groups**:

| Consumer                   | Group                  | Job                     | On failure                                   |
| -------------------------- | ---------------------- | ----------------------- | -------------------------------------------- |
| `OrderPersistenceConsumer` | `order-service`        | insert the order row    | offset not acknowledged → record redelivered |
| `NotificationConsumer`     | `notification-service` | "send" the email (log)  | 3 retries, 1 s apart → `orders.created.DLT`  |

Kafka delivers each record to **every group** and stores a **separate committed offset per group**. So:

- When a notification fails, only the `notification-service` consumer stops on that record. It retries
  3 times (blocking only its own partition for ~3 s), then publishes the record to `orders.created.DLT`
  and moves on. `DltLoggingConsumer` logs each dead letter at WARN.
- The `order-service` consumer never sees that failure. It has already read the same record, written the
  order to Postgres and acknowledged its own offset.
- Each consumer has its own listener container factory (manual ack for orders, retry + DLT for
  notifications), so their error handling can't interfere either.

Try it: an order from a user whose id starts with `fail-` always fails its notification.
`NotificationDltIntegrationTest` checks that such an order is in the database **and** in the DLT. On the
local stack, Kafka UI shows `order-service` at lag 0 while `notification-service` is still retrying.

The two consumers do share one application here. If the JVM goes down, both stop, and each resumes from
its own committed offset when it comes back.

## Load test

[`load-test/flash-sale.js`](load-test/flash-sale.js) creates a sale with stock 100 under a **fresh productId**,
then starts 1000 virtual users at once. Each VU has a unique userId and sends one `POST /orders`.
[`scripts/verify.sh`](scripts/verify.sh) then waits for the consumers and checks `remaining = 0`,
`buyers = 100` and `ordersInDb = 100`.

```bash
k6 run load-test/flash-sale.js        # or, without installing k6:
docker run --rm -v "$PWD:/work" -w /work -e BASE_URL=http://host.docker.internal:8080 grafana/k6 run load-test/flash-sale.js

./scripts/verify.sh                   # uses the productId of the last run (load-test/last-run.json)
```

k6 fails (exit code 99) unless exactly 100 buyers get 202 and all 1000 end in 202 or 409.
`verify.sh` exits 1 if any invariant is off.

**Results** (2026-11-29; Windows 11 laptop, app on the host, infrastructure and k6 v2.4.0 in Docker Desktop):

| Run | 202 | 409 SOLD_OUT | other | connect retries | duration | latency avg / p95 / max | verify.sh |
| --- | --- | ------------ | ----- | --------------- | -------- | ----------------------- | --------- |
| 1   | 100 | 900          | 0     | 222             | 612 ms   | 82 / 144 / 152 ms       | PASSED    |
| 2   | 100 | 900          | 0     | 0               | 572 ms   | 100 / 132 / 140 ms      | PASSED    |
| 3   | 100 | 900          | 0     | 161             | 609 ms   | 92 / 147 / 189 ms       | PASSED    |

Over all 26 runs that day, including runs during script development, the database always held exactly 100
orders per sale: no overselling, no duplicate, no lost order.

**Connect retries:** 1000 TCP connects in the same millisecond overflow the listen queue on this setup, even
with Tomcat's `accept-count` at 1000. The likely causes are Docker Desktop's port forwarding to the Windows
host and the smaller backlog limit of Windows client editions; the app itself logged no errors. The overflow
gets "connection refused" before reaching the app, so the script
retries those connects (up to 4 times, short backoff) and reports the count. A refused connection never
reached the server, so the retry cannot double-buy. Latency is measured on completed requests only.
`429` is always 0 because every VU is a different user sending one request.

## Trade-offs and limitations

- **Redis is the source of truth for stock.** That keeps the hot path to one Redis round trip. The cost:
  Redis runs **without persistence** in `infra/` (GAPS G11). If it restarts, the stock and buyers keys are
  gone, and new orders get 404 `SALE_NOT_FOUND` until the sale is created again. Re-creating it with the
  original stock would oversell against the orders already in Postgres. Mitigations: enable AOF, or rebuild
  the stock as `initial − count(orders)`.
- **Compensation instead of an outbox** (GAPS G2). If `send().get()` times out, the event may still be written
  after we returned 503 and gave the unit back, which can oversell by one. The real fix is a transactional
  outbox.
- **Dedup key set before the insert** (GAPS G1, as planned). If the insert fails, the redelivered record is
  skipped as a "duplicate" and that order is lost. Safer: set the key after the commit, or rely on the DB
  constraint alone.
- **The order consumer has no explicit error handling** (G6), and there is **no poison-pill protection**
  (G7). A record that can't be deserialized would loop in every consumer.
- **Blocking retries.** While a notification is being retried (~3 s), later notifications on that partition
  wait. Non-blocking retry topics would avoid it.
- **A new consumer group starts from the earliest offset.** When the notification consumer first joined an
  existing topic, it "emailed" every past order once.
- **Admin reset only touches Redis.** `POST /admin/sales` clears buyers in Redis but keeps Postgres rows. A
  user who buys again after a reset gets 202, but the order is rejected by `uq_user_product` (G3). The load
  test avoids this by using a fresh productId per run.
- **Fixed-window rate limit.** Up to 2× the limit is possible across a window boundary, and `INCR` + `EXPIRE`
  are not atomic (G9).
- **Single application, single node.** No authentication, payment, saga, Redis Cluster or Kubernetes, by design.

## Project layout

```
src/main/java/com/example/flashsale
├── api/          OrderController, AdminController, StockController, GlobalExceptionHandler, dto/
├── service/      OrderService, StockService, RateLimiter, ErrorCode, FlashSaleException
├── messaging/    OrderCreatedEvent, OrderEventProducer, OrderPersistenceConsumer,
│                 NotificationConsumer, DltLoggingConsumer
├── persistence/  OrderEntity, OrderRepository
└── config/       KafkaConfig, RedisConfig, FlashSaleProperties
src/main/resources/scripts/   reserve_stock.lua, release_stock.lua
infra/                        Docker Compose (kafka/, redis/, postgres/, combined docker-compose.yml)
load-test/flash-sale.js       k6 scenario
scripts/verify.sh             post-load-test invariant check
```
