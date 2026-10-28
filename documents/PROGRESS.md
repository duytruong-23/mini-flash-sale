# PROGRESS — Mini Flash Sale

> Tracks implementation of [PLAN.md](PLAN.md). Updated after every implementation step; PLAN.md itself stays unchanged.
> Status: ⬜ not started · 🟡 in progress · ✅ done (tests pass, reviewed) · ⛔ blocked

## Overview

| Phase | Title                              | Status | Commit |
| ----- | ---------------------------------- | ------ | ------ |
| 1     | Project setup & infrastructure     | 🟡 awaiting review | `phase-1: project setup & infrastructure` |
| 2     | Redis: stock & rate limit          | ⬜     |        |
| 3     | Kafka producer & Order consumer    | ⬜     |        |
| 4     | Notification consumer, retry & DLT | ⬜     |        |
| 5     | Load test & README                 | ⬜     |        |

## Checklist

### Phase 1 — Project setup & infrastructure
- [x] `git init` (GAPS G12) — repo already existed with remote `origin`
- [x] Maven project, Spring Boot 4.1.2, dependencies from PLAN §1
- [x] Docker Compose in `infra/` (one folder per service + combined `infra/docker-compose.yml`): kafka (KRaft) + kafka-ui (8081), redis + redisinsight (5540), postgres
- [x] `application.yml` for local services + `test` profile for Testcontainers
- [x] Flyway `V1__init.sql`
- [x] `/actuator/health` = UP
- **DoD:** `docker compose -f infra/docker-compose.yml up -d` + `./mvnw spring-boot:run` start cleanly; health UP; Kafka UI reachable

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

### 2026-10-28 — Phase 1: split Docker Compose into `infra/`
- **Done:** replaced root `docker-compose.yml` with:
  - `infra/kafka/docker-compose.yml` — kafka + kafka-ui
  - `infra/redis/docker-compose.yml` — redis + redisinsight (`REDIS_PORT` still supported)
  - `infra/postgres/docker-compose.yml` — postgres
  - `infra/docker-compose.yml` — project `mini-flash-sale`, pulls in all three via `include:`
  Service definitions are unchanged (same images, ports, container names, healthchecks).
- **Tests:** no Java change; `./mvnw test` not re-run. Manual: combined stack up → all healthy, Kafka UI cluster online (1 broker), Redis PONG, Postgres accepting; app on JDK 25 → `/actuator/health` UP (db, redis), 0 WARN/ERROR lines. Each folder also started on its own (7 rounds).
- **Deviations from plan:** PLAN.md Phase 1 compose bullet and DoD command edited to point at `infra/` (user request). Postgres got its own folder too, for a consistent layout.
- **Issues / open questions:** in the first per-folder round, `flashsale-redis` exited with code 1 right after the combined stack was taken down. Not reproduced in 6 later rounds; its logs were lost when `down` removed the container. Treating it as a one-off; if it recurs, check `docker logs flashsale-redis` before running `down`.
- **Commit:** `phase-1: split Docker Compose into infra/ folders`

### 2026-10-28 — Phase 1: IntelliJ + Maven only
- **Done:** removed Eclipse and VS Code entries from `.gitignore`; deleted generated Eclipse metadata (`.project`, `.classpath`, `.factorypath`, `.settings/`).
- **Tests:** no code change; not re-run.
- **Deviations from plan:** none.
- **Issues / open questions:** a Java language server based on Eclipse JDT (jdtls) recreates those files whenever it imports the Maven project. They are no longer ignored, so if they reappear they show as untracked — delete them, don't commit them.
- **Commit:** `phase-1: drop Eclipse and VS Code ignores (IntelliJ + Maven only)`

### 2026-10-28 — Phase 1: switch to Java 25
- **Done:** `pom.xml` `java.version` 21 → 25; PLAN §1 "Ngôn ngữ" row → Java 25 (LTS).
- **Tests:** `./mvnw clean test` on JDK 25.0.5 → 2 run, 0 failures, 0 errors. Class files are version 69 (Java 25).
- **Deviations from plan:** PLAN.md edited (user request: originally asked for Java 24; chose Java 25 LTS since 24 is out of support since Sept 2025).
- **Issues / open questions:** the machine-wide `JAVA_HOME` still points to JDK 21, and building with it now fails (`release version 25 not supported`). Set `JAVA_HOME=C:\Program Files\Java\jdk-25.0.5.0.2` before running `./mvnw`.
- **Commit:** `phase-1: target Java 25 LTS`

### 2026-10-28 — Phase 1
- **Done:**
  - `pom.xml` (Boot 4.1.2 parent, Java 21, starters from PLAN §1, Lombok annotation processor) + Maven wrapper 3.9.16
  - `FlashSaleApplication`
  - `docker-compose.yml`: kafka `apache/kafka:3.8.0` (KRaft), `redis:7-alpine`, `postgres:16-alpine`, `provectuslabs/kafka-ui:v0.7.2` (8081), `redis/redisinsight` (5540), with healthchecks
  - `application.yml` (local services, actuator `health,info` with details), `application-test.yml`
  - `db/migration/V1__init.sql` (PLAN §3.4)
  - Tests: `TestcontainersConfiguration` (Postgres, Redis, Kafka via `@ServiceConnection`), `FlashSaleApplicationTests` (health UP incl. db + redis; Flyway V1 applied and `orders` exists)
  - `.gitignore`
- **Tests:** `./mvnw test` → 2 run, 0 failures, 0 errors. Manual: `docker compose up -d --wait` all healthy; app started in ~3s; `/actuator/health` UP (db, redis); Kafka UI cluster `local` online (1 broker); RedisInsight reachable.
- **Deviations from plan:**
  - Kafka has a second listener `INTERNAL://kafka:29092` for containers, so Kafka UI can reach the broker (fixes GAPS G4). Host listener stays `PLAINTEXT://localhost:9092` as planned.
  - Redis host port is configurable with `REDIS_PORT` (default 6379, used by both compose and `application.yml`): on this machine 6379 is taken by another container (`redis_server`). Verified with `REDIS_PORT=6380`.
- **Issues / open questions:** none.
- **Commit:** `phase-1: project setup & infrastructure`
