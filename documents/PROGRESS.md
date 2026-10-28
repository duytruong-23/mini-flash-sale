# PROGRESS — Mini Flash Sale

> Tracks implementation of [PLAN.md](PLAN.md). Updated after every implementation step; PLAN.md itself stays unchanged.
> Status: ⬜ not started · 🟡 in progress · ✅ done (tests pass, reviewed) · ⛔ blocked

## Overview

| Phase | Title                              | Status | Commit |
| ----- | ---------------------------------- | ------ | ------ |
| 1     | Project setup & infrastructure     | ⬜     |        |
| 2     | Redis: stock & rate limit          | ⬜     |        |
| 3     | Kafka producer & Order consumer    | ⬜     |        |
| 4     | Notification consumer, retry & DLT | ⬜     |        |
| 5     | Load test & README                 | ⬜     |        |

## Checklist

### Phase 1 — Project setup & infrastructure
- [ ] `git init` (GAPS G12)
- [ ] Maven project, Spring Boot 4.1.2, dependencies from PLAN §1
- [ ] `docker-compose.yml`: kafka (KRaft), redis, postgres, kafka-ui (8081), redisinsight (5540)
- [ ] `application.yml` for local services + `test` profile for Testcontainers
- [ ] Flyway `V1__init.sql`
- [ ] `/actuator/health` = UP
- **DoD:** `docker compose up -d` + `./mvnw spring-boot:run` start cleanly; health UP; Kafka UI reachable

### Phase 2 — Redis: stock & rate limit
- [ ] `StockService` + `reserve_stock.lua`, return codes → business exceptions
- [ ] `RateLimiter` fixed window
- [ ] `AdminController` (`POST /admin/sales`), `StockController`
- [ ] `OrderController` + `OrderService` (reserve only, 202 with `orderId`)
- [ ] Integration test: 200 threads / stock 50 → exactly 50 succeed, final stock 0
- [ ] Integration test: same user buys twice → second gets 409
- **DoD:** tests pass, no overselling

### Phase 3 — Kafka producer & Order consumer
- [ ] `KafkaConfig`: topics, producer/consumer factories, container factory `AckMode.MANUAL`
- [ ] `OrderEventProducer` with `send().get(timeout)` + Redis compensation → 503
- [ ] `OrderPersistenceConsumer`: dedup → insert → ack
- [ ] `GET /orders?userId=`, `GET /admin/stats/{productId}`
- [ ] Test: order appears in DB within 10s (Awaitility)
- [ ] Test: same event sent twice → 1 DB row
- **DoD:** tests pass; messages visible in Kafka UI

### Phase 4 — Notification consumer, retry & DLT
- [ ] `NotificationConsumer` (group `notification-service`)
- [ ] Error handler: 3 retries, 1s backoff → `orders.created.DLT`
- [ ] `DltLoggingConsumer` logs WARN
- [ ] Test: user `fail-xyz` → message in DLT, order still saved in DB
- **DoD:** tests pass; README explains why the Order consumer is unaffected

### Phase 5 — Load test & README
- [ ] `load-test/flash-sale.js` (k6): stock 100, 1000 VUs, count 202 / 409 / 429
- [ ] `scripts/verify.sh`: `remaining = 0`, `buyers = 100`, `ordersInDb = 100`
- [ ] `README.md`: how to run, architecture, concepts, load-test results, trade-offs
- **DoD:** k6 completes, `verify.sh` passes

## Log

Newest first. One entry per implementation session.

<!--
### YYYY-MM-DD — Phase N
- **Done:** what was implemented (files/classes)
- **Tests:** `./mvnw test` result (pass/fail counts)
- **Deviations from plan:** anything done differently and why
- **Issues / open questions:** blockers, new gaps (add to GAPS.md if deferred)
- **Commit:** `phase-N: ...` (hash)
-->

_No entries yet._
