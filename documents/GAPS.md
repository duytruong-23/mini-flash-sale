# GAPS — Known issues in PLAN.md (deferred)

> Found while reviewing `PLAN.md` on 2026-10-28. The first version is built **as planned**; these are deliberately left for a later iteration.
> Spring Boot 4 specifics have already been folded into `PLAN.md` and are not listed here.

## Correctness

### G1. Consumer dedup can lose orders
**Where:** §3.3 / Phase 3 — `OrderPersistenceConsumer`: `SET NX` → INSERT → ack.
**Problem:** The Redis key is set *before* the DB insert. If the insert fails (DB down, timeout), the message is redelivered, `SET NX` returns false, and the order is skipped forever.
**Fix:** Set `processed:order:{orderId}` only *after* the DB commit (use Redis as a read-only fast path), or delete the key on failure, or rely solely on the DB unique constraint.

### G2. Publish-failure compensation can oversell
**Where:** §2 step 3 / Phase 3 — `send(...).get(timeout)` fails → INCR stock, SREM buyer.
**Problem:** A timeout on `get()` does not prove the message was not written. The broker may still persist it after we compensated. Another user then takes the restored unit → orders in DB > initial stock.
**Fix (short term):** make the `get()` timeout longer than producer `delivery.timeout.ms` so the future completes with the producer's own verdict; document residual risk. **Real fix:** Transactional Outbox (already in §6).

### G3. Re-running the load test breaks `verify.sh` — ✅ resolved in Phase 5 for the load test
**Where:** Phase 5 — `POST /admin/sales` resets Redis only.
**Problem:** Postgres keeps previous orders. On a second run with the same `productId`, `ordersInDb` accumulates and reused userIds hit `uq_user_product`.
**Fix:** use a fresh `productId` per k6 run (e.g. timestamp suffix), or have the admin reset also delete that product's orders.
**Done:** k6 uses `flash-<timestamp>` per run, and userIds carry that suffix. The admin reset itself still touches only Redis (a re-buy after a reset gets 202 but is rejected by `uq_user_product`); documented in README trade-offs.

## Infrastructure / configuration

### G4. Kafka advertised listener unreachable from Kafka UI — ✅ resolved in Phase 1
**Where:** Phase 1 — compose only defines `PLAINTEXT://localhost:9092`.
**Problem:** Kafka UI runs in the Docker network; a broker advertising `localhost` is unreachable from it.
**Fix:** two listeners — `EXTERNAL://localhost:9092` for the host app, `INTERNAL://kafka:29092` for containers.

### G5. One listener container factory is not enough
**Where:** §3.3 / Phase 3 `KafkaConfig`.
**Problem:** Order consumer needs `AckMode.MANUAL`; Notification consumer needs the retry + DLT error handler. These are different factories.
**Fix:** define two `ConcurrentKafkaListenerContainerFactory` beans and reference them via `containerFactory` on each `@KafkaListener`.

### G6. Order consumer error handling undefined
**Problem:** Default `DefaultErrorHandler` retries ~10 times with no backoff, then logs and skips (offset committed) — the order is silently lost.
**Fix:** explicit backoff + recoverer (e.g. DLT `orders.created.order-service.DLT`) for the order consumer too.

### G7. No poison-pill protection
**Problem:** An undeserializable record makes the consumer fail in a loop.
**Fix:** wrap value deserializer in `ErrorHandlingDeserializer` (delegate `JacksonJsonDeserializer`).

## Missing features

### G14. No reconciliation between Redis stock and PostgreSQL orders
**Where:** nothing compares the two stores automatically; only `GET /admin/stats/{productId}` and `scripts/verify.sh`, both manual.
**Problem:** Redis and Postgres can drift apart unnoticed: a buyer in Redis with no order row (G1, G6), or an order row with no buyer in Redis (G2, or a Redis restart, G11).
**Fix:** a scheduled job that compares buyers in Redis with orders in Postgres per product and logs a WARN on a mismatch.
- Ignore recent orders: a reservation whose event is still in Kafka is not a mismatch.
- Persist the initial stock (e.g. a `sales` table). It is not stored anywhere today, so `remaining = initial - orders` can't be checked.
- With several app instances, take a Redis lock (`SET key token NX PX`, released only by its owner) so one instance runs the job at a time.
- Report only at first; automatic repair comes later.

## Minor

- **G8.** k6 uses one unique userId per VU, so 429 will always be 0. Fine, but say so in the README. — ✅ said in README (Load test).
- **G9.** Rate limiter `INCR` then `EXPIRE` is not atomic. Since the key contains `epochMinute`, the worst case is a key without TTL (memory leak), not a locked-out user. Could use a Lua script or `SET key 0 EX 60 NX` + `INCR`.
- **G10.** Keep `orders.created.DLT` partitions ≥ source partitions: `DeadLetterPublishingRecoverer` publishes to the same partition number by default.
- **G11.** Redis has no persistence in compose → restart loses stock and buyers. Enable AOF (`--appendonly yes`) or document it as the main trade-off in the README. — documented as the first README trade-off; AOF not enabled.
- **G12.** ~~Project folder is not a git repo yet~~ — ✅ not an issue: the repo already existed (remote `origin`).
- **G13.** `RateLimiter.check` computes `epochSecond / window.toSeconds()`. A `flashsale.rate-limit.window` under 1 s (e.g. `500ms`, or a bare `60`, which binds as 60 ms) gives `toSeconds() == 0` → `ArithmeticException` on every order request. Found while writing `documents/config/rate-limit.md` (2026-12-14). Fix: validate `window >= 1s` at startup (`@Validated` + a check in the `RateLimit` record), or compute the index in milliseconds.
