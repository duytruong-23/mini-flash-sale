# PROGRESS — Mini Flash Sale

> Tracks implementation of [PLAN.md](PLAN.md). Updated after every implementation step; PLAN.md itself stays unchanged.
> Status: ⬜ not started · 🟡 in progress · ✅ done (tests pass, reviewed) · ⛔ blocked

## Overview

| Phase | Title                              | Status | Commit |
| ----- | ---------------------------------- | ------ | ------ |
| 1     | Project setup & infrastructure     | ✅     | `phase-1: project setup & infrastructure` (+ 4 follow-ups) |
| 2     | Redis: stock & rate limit          | ✅     | `phase-2: redis stock reservation & rate limit` |
| 3     | Kafka producer & Order consumer    | ✅     | `phase-3: kafka producer & order persistence consumer` |
| 4     | Notification consumer, retry & DLT | ✅     | `phase-4: notification consumer with retry & DLT` |
| 5     | Load test & README                 | ✅     | `phase-5: k6 load test, verify script & README` |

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
- [x] `StockService` + `reserve_stock.lua`, return codes → business exceptions
- [x] `RateLimiter` fixed window
- [x] `AdminController` (`POST /admin/sales`), `StockController`
- [x] `OrderController` + `OrderService` (reserve only, 202 with `orderId`)
- [x] Integration test: 200 threads / stock 50 → exactly 50 succeed, final stock 0
- [x] Integration test: same user buys twice → second gets 409
- **DoD:** tests pass, no overselling

### Phase 3 — Kafka producer & Order consumer
- [x] `KafkaConfig`: topics, producer/consumer factories, container factory `AckMode.MANUAL`
- [x] `OrderEventProducer` with `send().get(timeout)` + Redis compensation → 503
- [x] `OrderPersistenceConsumer`: dedup → insert → ack
- [x] `GET /orders?userId=`, `GET /admin/stats/{productId}`
- [x] Test: order appears in DB within 10s (Awaitility)
- [x] Test: same event sent twice → 1 DB row
- **DoD:** tests pass; messages visible in Kafka UI

### Phase 4 — Notification consumer, retry & DLT
- [x] `NotificationConsumer` (group `notification-service`)
- [x] Error handler: 3 retries, 1s backoff → `orders.created.DLT`
- [x] `DltLoggingConsumer` logs WARN
- [x] Test: user `fail-xyz` → message in DLT, order still saved in DB
- **DoD:** tests pass; README explains why the Order consumer is unaffected

### Phase 5 — Load test & README
- [x] `load-test/flash-sale.js` (k6): stock 100, 1000 VUs, count 202 / 409 / 429
- [x] `scripts/verify.sh`: `remaining = 0`, `buyers = 100`, `ordersInDb = 100`
- [x] `README.md`: how to run, architecture, concepts, load-test results, trade-offs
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

### 2026-11-29 — Phase 5 reviewed — all phases done
- **Done:** user approved Phase 5 → ✅. All five phases of PLAN.md are implemented and reviewed. Since the Phase 5 entry: removed the untracked Eclipse files (`bin/`, `.settings/`, `.classpath`, `.factorypath`, `.project`) and the README's Eclipse tip (commit `docs: drop Eclipse language-server tip from README`). The jdtls-lsp Claude Code plugin that generated them is disabled in the user's Claude Code settings (outside the repo).
- **Tests:** n/a (last run: `./mvnw clean test` → 26 run, 0 failures, 0 errors).
- **Deviations from plan:** none.
- **Issues / open questions:** open gaps G1, G2, G6, G7, G9 (see GAPS.md and README trade-offs) are the natural next iteration.
- **Commit:** not committed yet.

### 2026-11-29 — Phase 5
- **Done:**
  - `load-test/flash-sale.js` (k6) — setup creates a sale with stock 100 under a fresh `flash-<timestamp>` productId; 1000 VUs (`per-vu-iterations`, 1 each), unique userId per VU; counters for 202 / 409 `SOLD_OUT` / 409 `ALREADY_PURCHASED` / 429 / other; thresholds: exactly 100 × 202, 0 other, all checks pass, p95 < 5s; `handleSummary` prints a short table and writes `load-test/last-run.json` (gitignored). `BASE_URL`, `STOCK`, `BUYERS`, `PRODUCT_ID` are configurable.
  - `scripts/verify.sh` — reads `/admin/stats/{productId}` (productId from the argument or `last-run.json`), waits up to 30s for `ordersInDb == buyers`, checks `remaining = 0`, `buyers = 100`, `ordersInDb = 100`; exit 0/1. Plain bash + curl + sed (no jq).
  - `README.md` — how to run, architecture, Redis keys, API, concepts applied, consumer independence (from Phase 4), load-test instructions and results, trade-offs, project layout.
  - `application.yml`: `server.tomcat.accept-count: 1000` (moved from the test profile, where it was 500).
  - GAPS: G3 resolved for the load test (fresh productId); G8 and G11 covered in the README.
- **Tests:** `./mvnw clean test` → 26 run, 0 failures, 0 errors. Load test (k6 v2.4.0 in Docker against the app on the host, local stack): final script passed 9 of 9 consecutive runs. Each run: 100 × 202, 900 × 409 `SOLD_OUT`, 0 other, ~0.6s, p95 130–150 ms; `verify.sh` PASSED every time. Across all 26 runs (including those during script development), Postgres held exactly 100 orders per sale (2601 persisted = 26 × 100 + 1 from a negative check, 0 duplicates). `verify.sh` negative checks: partly sold sale → exit 1 with FAIL lines; unknown productId → exit 1.
- **Deviations from plan:**
  - k6 runs from the official `grafana/k6` Docker image (user's choice; nothing installed on Windows). `BASE_URL=http://host.docker.internal:8080`.
  - Refused connects are retried in the k6 script (up to 4 retries, short backoff) and counted (`connect_retries`, 0–289 per run). With 1000 simultaneous connects, between 0 and 524 per run were refused before reaching the app, even with `accept-count: 1000`. Likely causes: Docker Desktop port forwarding to the Windows host and the Windows client backlog limit. The app logged no errors. A refused connection never reached the server, so retrying can't double-buy. Thresholds are therefore on each buyer's final outcome rather than `http_req_failed`, and latency is reported for completed requests only. A start-jitter variant was tried first and dropped: 1s jitter removed the refusals but cut concurrency to ~10 requests in flight, and 100–300 ms jitter still had refusals.
  - First run failed `http_req_failed` because the setup's 201 wasn't in the expected statuses; fixed (201 added).
- **Issues / open questions:**
  - The connect-retry workaround is specific to this environment; on Linux, or with k6 running natively, it should usually report 0 retries. Not verified here.
  - G1, G2, G6, G7, G9 remain open (README trade-offs).
- **Commit:** `phase-5: k6 load test, verify script & README` (hash: see `git log`)

### 2026-11-29 — Phase 4 reviewed
- **Done:** user approved Phase 4 → ✅.
- **Tests:** n/a.
- **Deviations from plan:** none.
- **Issues / open questions:** none.
- **Commit:** included in the Phase 5 commit.

### 2026-11-29 — Phase 4
- **Done:**
  - `messaging/NotificationConsumer` (group `notification-service`) — logs "Sending email to {userId} for order {orderId}"; throws for user ids starting with `fail-`
  - `config/KafkaConfig` — second listener factory `notificationContainerFactory`: `DefaultErrorHandler` + `DeadLetterPublishingRecoverer` → `orders.created.DLT` (same partition), `FixedBackOff(1000, 3)`. The error handler is built inside the factory method, not declared as a bean, so Boot doesn't also attach it to its default factory.
  - `messaging/DltLoggingConsumer` (group `dlt-logger`, Boot's default factory) — logs each dead letter at WARN with original topic and exception message from the DLT headers
  - `FlashSaleProperties.Kafka` + `application.yml`: `notification-retries: 3`, `notification-backoff: 1s`
  - `README.md` (new, Phase 5 completes it) — section "Why a failing notification does not affect order persistence"
- **Tests:** `./mvnw clean test` → 26 run, 0 failures, 0 errors; then 2 more full runs green. New: `NotificationDltIntegrationTest` — order by `fail-xyz-<uuid>` is in Postgres within 10s, and its record appears in the DLT within 20s (read with a throwaway consumer group) with key = userId, `kafka_dlt-original-topic = orders.created`, and an exception message containing "Simulated email failure". Log shows 4 attempts ~1.1s apart, then the dead-letter WARN.
  Manual, against the local stack: a normal order and a `fail-xyz-…` order → both 202 and both persisted. Mid-retry snapshot in Kafka UI showed `order-service` lag 0 while `notification-service` lag 1 and the DLT was still empty. After the retries: `orders.created.DLT` has 1 message, `DltLoggingConsumer` logged it, and all three groups are at lag 0.
- **Deviations from plan:**
  - The DLT partition is set explicitly with a destination resolver (`dltTopic`, same partition) rather than relying on the recoverer's default topic-name suffix.
  - README.md is created now (PLAN puts it in Phase 5) because the Phase 4 DoD asks for the explanation there. It holds only that section plus a work-in-progress note.
- **Issues / open questions:**
  - When `notification-service` first joined on the local stack, it emailed the 3 orders from the Phase 3 manual check: a new group starts at `auto-offset-reset: earliest`. Expected; worth one line in the README trade-offs (Phase 5).
  - A failing notification blocks later notifications on the same partition for ~3s while it retries (blocking retries). That's fine at this scale; non-blocking retry topics would avoid it. Not needed now.
  - G6 (order consumer error handling) and G7 (poison pill) are still open. A record that can't be deserialized would now loop in all three consumers.
- **Commit:** `phase-4: notification consumer with retry & DLT` (hash: see `git log`)

### 2026-11-29 — Phase 3 reviewed
- **Done:** user approved Phase 3 → ✅.
- **Tests:** n/a.
- **Deviations from plan:** none.
- **Issues / open questions:** none.
- **Commit:** included in the Phase 4 commit.

### 2026-11-29 — Phase 3
- **Done:**
  - `config/KafkaConfig` — `NewTopic` beans `orders.created` and `orders.created.DLT` (3 partitions, replication 1), listener factory `orderContainerFactory` with `AckMode.MANUAL`
  - Producer/consumer settings in `application.yml` (`spring.kafka.*`): `acks=all`, `enable.idempotence=true`, `max.block.ms=3000`, `JacksonJsonSerializer` / `JacksonJsonDeserializer` (Jackson 3) with a default value type instead of class-name headers, `auto-offset-reset: earliest`
  - `config/FlashSaleProperties.Kafka` — topic names, partitions, `send-timeout: 5s`, `dedup-ttl: 24h`
  - `messaging/OrderCreatedEvent` (record), `messaging/OrderEventProducer` (`send(topic, userId, event).get(timeout)`; any failure → `EventPublishException`)
  - `service/OrderService` — publishes after reserving; on `EventPublishException` calls `StockService.release` and returns 503 `ORDER_NOT_PUBLISHED`
  - `scripts/release_stock.lua` + `StockService.release` (SREM buyer, INCR stock only if the user was a buyer) and `StockService.buyerCount`
  - `persistence/OrderEntity`, `persistence/OrderRepository`
  - `messaging/OrderPersistenceConsumer` (group `order-service`) — Redis `SET NX processed:order:{id}` → INSERT → `ack.acknowledge()`; `DataIntegrityViolationException` is logged as a duplicate and acked
  - `GET /orders?userId=` (newest first), `GET /admin/stats/{productId}` (`remaining`, `buyers`, `ordersInDb`; 404 for an unknown sale)
- **Tests:** `./mvnw clean test` → 25 run, 0 failures, 0 errors (22 at first, then 3 more for the fix below; 4 consecutive green runs of the 22 before that). New: `OrderPersistenceIntegrationTest` (order in DB ≤ 10s via Awaitility, then `GET /orders` and stats; same event twice → 1 row; duplicate caught by the DB constraint when the Redis key is gone; stats 404), `OrderServiceTest` (Mockito: publish failure → release + `ORDER_NOT_PUBLISHED`; nothing published when the reservation fails), `OrderEventProducerTest` (sync `KafkaException`, failed future, timeout → all `EventPublishException`), `StockServiceTest` (release restores stock, idempotent, no-op for non-buyers). The 200-thread test now also waits until `ordersInDb = 50`.
  Manual, against `infra/docker-compose.yml` + `./mvnw spring-boot:run`: 2 orders → 202, then 409 `SOLD_OUT` and 409 `ALREADY_PURCHASED`; stats `remaining 0, buyers 2, ordersInDb 2`. Kafka UI (API): `orders.created` has 3 partitions and the 2 messages; group `order-service` STABLE, lag 0. With Kafka stopped: 503 `ORDER_NOT_PUBLISHED` in ~3s and the unit is back in stock.
- **Deviations from plan:**
  - Producer and consumer factories are Spring Boot's, configured in `application.yml`, instead of hand-written beans in `KafkaConfig` (less code; PLAN §5.4 asks for config in yml anyway). `KafkaConfig` defines only the topics and the manual-ack listener factory. The listener factory has its own name, so Phase 4 can add a second one for the notification consumer (GAPS G5).
  - The DLT topic is created now (PLAN §3.3 lists it with the topics); nothing reads or writes it until Phase 4.
  - Compensation is a Lua script that gives stock back only if the user was still a buyer, so a repeated release can't add stock. PLAN said "INCR stock, SREM buyer".
  - Bug found during the manual check and fixed: with the broker down, `KafkaTemplate.send()` blocked for `max.block.ms` (default 60s) and then **threw** instead of returning a failed future. The producer caught only future failures, so the client got 500 after 60s and the reserved unit was never given back. Now every exception from `send()` becomes `EventPublishException`, and `max.block.ms` is 3000.
- **Issues / open questions:**
  - Known gaps that are now live code, left as planned: G1 (dedup key set before the insert), G2 (a timed-out send may still be written; the cap on `max.block.ms` does not change that), G6 (order consumer has the default error handler), G7 (no poison-pill protection).
  - Re-buying after an admin reset (`resetClearsBuyers` test) returns 202, but the second order is rejected by `uq_user_product` and never stored. That's GAPS G3 seen from the API side.
  - Hibernate logs the expected unique-constraint violations at ERROR (`org.hibernate.orm.jdbc.error`), even though the consumer handles them. Left as is so real SQL errors stay visible.
  - Build environment: the IDE's Eclipse-based Java language server (jdtls) compiles into `target/classes` **without Lombok**, which made a later `./mvnw spring-boot:run` fail with "constructor … required: no arguments". `./mvnw clean …` fixes it. It also recreates `.classpath`, `.factorypath`, `.settings/` and now `bin/` (all untracked, not committed).
- **Commit:** `phase-3: kafka producer & order persistence consumer` (hash: see `git log`)

### 2026-11-29 — Phase 2 reviewed
- **Done:** user approved Phase 2 → ✅. The Phase 2 commit was amended after the log entry below (it now also contains a one-line `documents/LEARNINGS.md` change) and pushed; its hash is now `a249cd3`.
- **Tests:** n/a.
- **Deviations from plan:** none.
- **Issues / open questions:** none.
- **Commit:** included in the Phase 3 commit.

### 2026-11-25 — Phase 2
- **Done:**
  - `scripts/reserve_stock.lua` (PLAN §3.2) loaded as `RedisScript<Long>` in `config/RedisConfig`
  - `service/StockService` — `initSale` (set stock, delete buyers), `reserve` (Lua; -3/-2/-1 → `FlashSaleException` with `ErrorCode` SALE_NOT_FOUND / ALREADY_PURCHASED / SOLD_OUT), `remaining`
  - `service/RateLimiter` — fixed window `rl:{userId}:{windowIndex}`, INCR + EXPIRE when count = 1, limit from `config/FlashSaleProperties` (`flashsale.rate-limit.max-requests: 5`, `window: 60s`); takes a `Clock` bean (declared in `FlashSaleApplication`)
  - `service/OrderService` — rate limit → reserve → new `orderId` (no Kafka yet)
  - `api/AdminController` (`POST /admin/sales` → 201), `api/StockController` (`GET /products/{id}/stock`), `api/OrderController` (`POST /orders` → 202 `{orderId}`), DTO records with Bean Validation, `api/GlobalExceptionHandler` (extends `ResponseEntityExceptionHandler`; business errors → `ProblemDetail` with a `code` property)
  - Tests: `AbstractIntegrationTest` (shared `@SpringBootTest(RANDOM_PORT)` setup, so all classes reuse one context and one set of containers; `FlashSaleApplicationTests` now extends it), `OrderFlowIntegrationTest` (real HTTP), `RateLimiterTest` (pinned clock)
- **Tests:** `./mvnw test` → 12 run, 0 failures, 0 errors; then 5 consecutive full runs all green. `concurrentBuyersNeverOversell`: 200 threads released by a latch, stock 50 → exactly 50 × 202 with distinct `orderId`s, 150 × 409 `SOLD_OUT`, stock 0, SCARD buyers 50. Also covered: same user twice → 409 `ALREADY_PURCHASED` (`application/problem+json`), unknown sale → 404, stock endpoint, admin reset clears buyers, invalid bodies → 400, rate limit 5/min then `RATE_LIMITED`, TTL set, next window fresh, users independent.
- **Deviations from plan:**
  - One `FlashSaleException` + `ErrorCode` enum instead of one exception class per error — less code, same mapping.
  - The 429 path is tested at service level with a fixed `Clock` rather than over HTTP, so a test can't flake when it straddles a minute boundary.
  - Test profile sets `server.tomcat.accept-count: 500`: with the default 100, one of the first runs failed with `ConnectException` (200 simultaneous connects on Windows). Not a stock bug.
- **Issues / open questions:** the same accept-queue limit will matter for the Phase 5 k6 run (1000 VUs) against the real app; decide then whether to raise it in `application.yml`.
- **Commit:** `phase-2: redis stock reservation & rate limit` (hash: see `git log`)

### 2026-11-25 — Phase 1 reviewed
- **Done:** user approved Phase 1 → ✅. Also part of Phase 1 but missing from this log: commit `phase-1: keep LF line endings for mvnw and shell scripts` (`bda316a`).
- **Tests:** n/a.
- **Deviations from plan:** none.
- **Issues / open questions:** none.
- **Commit:** not committed separately (included in the Phase 2 commit).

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
