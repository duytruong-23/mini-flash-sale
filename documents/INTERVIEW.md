# INTERVIEW — Likely questions about Mini Flash Sale

Short answers, based on what the code does today. `G<n>` refers to [GAPS.md](GAPS.md).

## Redis

### 1. How do you prevent overselling?
A Lua script checks the stock, checks the buyer, decrements the stock and records the buyer.
Redis runs the whole script atomically. No other request can run in between.
Code: `reserve_stock.lua`.

### 2. Why Lua instead of a distributed lock?
A lock needs extra round trips to acquire and release. Buyers wait for each other.
The lock can also expire while its owner is still working.
The script does everything in one call, so no lock is needed.

### 3. When would you use a distributed lock?
When the protected work is long or spans several systems.
Example: a scheduled job that only one app instance should run at a time (G14, not built yet).

### 4. How does the rate limiter work?
It is a fixed window: 5 requests per user per minute.
Each request does `INCR rl:{userId}:{minute}`. The first one also sets a 60 s expiry.
Above 5, the API returns 429.

### 5. What is the weakness of a fixed window?
Bursts at the boundary. A user can send 5 requests at 10:00:59 and 5 more at 10:01:00.
A sliding window or token bucket fixes this.

### 6. Is the rate limiter atomic?
Not fully. `INCR` and `EXPIRE` are two calls (G9).
A crash between them leaves a key that never expires.
The key contains the minute, so this wastes a little memory but does not block the user.
A small Lua script would fix it.

### 7. What happens if Redis restarts?
Stock and buyers are lost, because Redis has no persistence here (G11).
New orders get 404 until the sale is created again.
Fix: enable AOF, or rebuild the stock as `initial stock - orders in PostgreSQL`.
The initial stock is not saved anywhere yet, so it would need a table first (G14).

## Kafka

### 8. Why use Kafka here?
The API only reserves stock and publishes an event. It returns 202 without waiting for the database.
Order saving and notifications run separately, and each can fail without affecting the other.

### 9. Why is the message key `userId`?
Messages with the same key go to the same partition, so each user's events stay in order.
With `productId`, one popular product would send everything to a single partition.

### 10. How do you handle duplicate messages?
Delivery is at-least-once, so duplicates can happen. There are two checks:
1. Redis `SET NX processed:order:{orderId}` skips most duplicates quickly.
2. A unique constraint on `order_id` in PostgreSQL catches the rest.

### 11. What if the consumer crashes after saving but before committing the offset?
Kafka delivers the message again. The Redis key already exists, so the consumer skips it and commits.

### 12. What if the database insert fails after the Redis key is set?
The order can be lost (G1). The redelivered message looks like a duplicate and is skipped.
Fix: set the key after the database commit, or rely only on the unique constraint.

### 13. What if publishing to Kafka fails?
The stock is released with a second Lua script, and the API returns 503.
The script is safe to run twice. It returns stock only if the user is still a buyer.

### 14. What if the send times out but the message was written?
The stock is released, but the order still gets saved. That can oversell by one (G2).
Fix: a transactional outbox. Save the order and the event in one database transaction, then publish from there.

### 15. How do retry and the dead-letter topic work?
A failed notification is retried 3 times, 1 second apart.
Then it goes to `orders.created.DLT`, and the consumer moves on.
These retries block the partition for about 3 seconds. Retry topics would avoid that.

### 16. Why doesn't a failed notification affect the order?
The two consumers are in different consumer groups. Each group has its own offsets.
The order consumer keeps reading while the notification consumer retries.

## Testing and design

### 17. How did you prove there is no overselling?
- Integration test: 200 threads, stock 50. Exactly 50 succeed.
- k6 load test: 1,000 buyers, stock 100. Exactly 100 orders in PostgreSQL, p95 about 150 ms.

The load test ran on one laptop. It shows correctness under concurrency, not production capacity.
It also does not cover the failure cases in questions 7, 12 and 14.

### 18. Why Testcontainers instead of mocks?
The important behaviour is in Redis scripts, Kafka offsets and database constraints.
Mocks cannot prove those work.

### 19. How would you detect a mismatch between Redis and PostgreSQL?
Today, only `/admin/stats/{productId}` and `verify.sh` show it, and both are manual.
The next step is a scheduled reconciliation job (G14).

### 20. What would you improve first?
1. Fix the deduplication order (G1). It is a small change and prevents lost orders.
2. Add error handling to the order consumer (G6, G7).
3. Replace the stock compensation with an outbox (G2).
4. Add the reconciliation job (G14).
