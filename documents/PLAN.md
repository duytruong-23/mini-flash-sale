# PLAN — Mini Flash Sale (Spring Boot + Kafka + Redis)

> File này là kế hoạch triển khai dành cho Claude Code. Làm **tuần tự từng Phase**; cuối mỗi Phase phải chạy được, test pass, và **dừng lại để người dùng review** trước khi sang Phase tiếp theo.
>
> Các lỗ hổng đã biết nhưng cố ý để lại cho bản sau: xem [GAPS.md](GAPS.md).

---

## 0. Mục tiêu

Xây dựng hệ thống flash sale tối giản: **1 sản phẩm, tồn kho giới hạn, nhiều user cùng mua**. Yêu cầu:

- Không bao giờ bán vượt tồn kho (no overselling) dưới tải cao.
- Mỗi user chỉ mua được 1 lần cho mỗi sản phẩm.
- Đặt hàng xử lý bất đồng bộ qua Kafka; consumer idempotent; có retry + DLT.

**Ngoài phạm vi (KHÔNG làm):** UI, authentication, thanh toán thật, saga, Kafka Streams, Redis Cluster, Kubernetes.

---

## 1. Tech stack

| Thành phần    | Lựa chọn                                                                                                                                                                                                                                              |
| ------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Ngôn ngữ      | Java 25 (LTS)                                                                                                                                                                                                                                               |
| Framework     | Spring Boot **4.1.2** (stable mới nhất, đã kiểm tra trên Maven Central 2026-10-28), Maven                                                                                                                                                                                  |
| Dependencies  | `spring-boot-starter-webmvc`, `spring-boot-starter-data-redis`, `spring-boot-starter-kafka`, `spring-boot-starter-data-jpa`, `postgresql`, `spring-boot-starter-flyway` + `flyway-database-postgresql`, `spring-boot-starter-validation`, `spring-boot-starter-actuator`, `lombok` |
| Test          | `spring-boot-starter-webmvc-test`, `spring-boot-starter-data-redis-test`, `spring-boot-starter-kafka-test`, `spring-boot-starter-data-jpa-test`, `spring-boot-testcontainers`, Testcontainers 2 (`testcontainers-kafka`, `testcontainers-postgresql`, `testcontainers-junit-jupiter`) + container Redis (`GenericContainer` image `redis:7-alpine`), `awaitility` |

**Lưu ý Spring Boot 4** (version do BOM của Boot 4.1.2 quản lý: Spring Kafka 4.1.2, Jackson 3.1.7, Flyway 12.4.0, Testcontainers 2.0.5, Lombok 1.18.48 — không khai báo version thủ công):

- Auto-configuration đã tách module: phải dùng `spring-boot-starter-kafka` / `spring-boot-starter-flyway`, chỉ thêm `spring-kafka` / `flyway-core` thì **không** có auto-config. `spring-boot-starter-web` đã deprecated → dùng `spring-boot-starter-webmvc`.
- Mỗi test starter `spring-boot-starter-<tech>-test` đã kéo theo `spring-boot-starter-test`, không cần khai báo riêng.
- Jackson 3: package `tools.jackson.*` (riêng `com.fasterxml.jackson.annotation` giữ nguyên). Kafka dùng `JacksonJsonSerializer` / `JacksonJsonDeserializer` (các class `JsonSerializer` / `JsonDeserializer` cũ là Jackson 2, đã deprecated).
- Testcontainers 2: artifact có tiền tố `testcontainers-`; dùng `org.testcontainers.kafka.KafkaContainer` (image `apache/kafka`) và `org.testcontainers.postgresql.PostgreSQLContainer`. Nối vào Spring bằng `@ServiceConnection` (Redis: `@ServiceConnection(name = "redis")`).
- `@SpringBootTest` không còn tự cấp `MockMvc` / `TestRestTemplate` → thêm `@AutoConfigureMockMvc` hoặc `@AutoConfigureTestRestTemplate`. `@MockBean` đã bị xoá → dùng `@MockitoBean`.
| Hạ tầng local | Docker Compose: `apache/kafka:3.8.0` (KRaft, không Zookeeper), `redis:7-alpine`, `postgres:16-alpine`, `provectuslabs/kafka-ui`, `redis/redisinsight`                                                                                                 |
| Load test     | k6                                                                                                                                                                                                                                                    |

Để giữ gọn: **một ứng dụng Spring Boot duy nhất** chứa cả REST API, Order consumer và Notification consumer (2 consumer group khác nhau).

---

## 2. Kiến trúc & luồng

```
Client ──POST /orders──▶ OrderController
                           │
                           ├─ 1. Rate limit (Redis INCR + EXPIRE)
                           ├─ 2. Lua script: check stock + check buyer + DECR + SADD (atomic)
                           ├─ 3. Publish OrderCreatedEvent ──▶ Kafka topic `orders.created`
                           │      (nếu publish lỗi → bù trừ: INCR stock, SREM buyer)
                           └─ 4. Trả 202 Accepted {orderId}

Kafka `orders.created` (3 partitions, key = userId)
   ├─▶ OrderPersistenceConsumer  (group: order-service)
   │      dedup Redis SET NX → INSERT Postgres (unique order_id) → ack thủ công
   └─▶ NotificationConsumer      (group: notification-service)
          giả lập gửi email (log) → lỗi: retry 3 lần (backoff 1s) → `orders.created.DLT`
```

---

## 3. Thiết kế chi tiết

### 3.1 Redis keys

| Key                         | Kiểu                  | Ý nghĩa                                    |
| --------------------------- | --------------------- | ------------------------------------------ |
| `sale:{productId}:stock`    | String (int)          | Tồn kho còn lại                            |
| `sale:{productId}:buyers`   | Set                   | userId đã mua                              |
| `rl:{userId}:{epochMinute}` | String (int), TTL 60s | Rate limit fixed window, tối đa 5 req/phút |
| `processed:order:{orderId}` | String, TTL 24h       | Dedup cho Order consumer                   |

### 3.2 Lua script `reserve_stock.lua` (đặt trong `src/main/resources/scripts/`)

```lua
-- KEYS[1] = stock key, KEYS[2] = buyers key, ARGV[1] = userId
local stock = redis.call('GET', KEYS[1])
if not stock then return -3 end                                   -- sale chưa khởi tạo
if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then return -2 end  -- đã mua
if tonumber(stock) <= 0 then return -1 end                        -- hết hàng
redis.call('DECR', KEYS[1])
redis.call('SADD', KEYS[2], ARGV[1])
return tonumber(stock) - 1
```

Load bằng `DefaultRedisScript<Long>`, gọi qua `StringRedisTemplate.execute(...)`.

### 3.3 Kafka

- Topic `orders.created`: 3 partitions, replication 1. Topic `orders.created.DLT`: 3 partitions. Tạo bằng bean `NewTopic` (`TopicBuilder`).
- Producer: `acks=all`, `enable.idempotence=true`, `JacksonJsonSerializer` (Jackson 3), key = `userId`.
- Event `OrderCreatedEvent` (Java record): `orderId (UUID)`, `userId`, `productId`, `createdAt (Instant)`.
- **OrderPersistenceConsumer**: `AckMode.MANUAL`; chỉ `ack.acknowledge()` sau khi ghi DB thành công.
- **NotificationConsumer**: `DefaultErrorHandler` + `DeadLetterPublishingRecoverer` + `FixedBackOff(1000L, 3)`. Để test DLT: nếu `userId` bắt đầu bằng `"fail-"` thì throw exception.
- Thêm consumer nhỏ đọc `orders.created.DLT` và chỉ log `WARN` (để quan sát).

### 3.4 Postgres (Flyway `V1__init.sql`)

```sql
CREATE TABLE orders (
  id          BIGSERIAL PRIMARY KEY,
  order_id    UUID        NOT NULL UNIQUE,
  user_id     VARCHAR(64) NOT NULL,
  product_id  VARCHAR(64) NOT NULL,
  status      VARCHAR(20) NOT NULL DEFAULT 'CREATED',
  created_at  TIMESTAMPTZ NOT NULL,
  CONSTRAINT uq_user_product UNIQUE (user_id, product_id)
);
```

Idempotency 2 lớp: Redis `SET NX` (fast path) + unique constraint DB (nguồn sự thật). Nếu gặp `DataIntegrityViolationException` → coi là đã xử lý, log và ack.

### 3.5 REST API

| Method | Path                          | Mô tả                                                       | Response                                                                                               |
| ------ | ----------------------------- | ----------------------------------------------------------- | ------------------------------------------------------------------------------------------------------ |
| POST   | `/admin/sales`                | Body `{productId, stock}`: set stock, xoá buyers set        | 201                                                                                                    |
| POST   | `/orders`                     | Body `{userId, productId}`                                  | 202 `{orderId}` · 409 `SOLD_OUT` · 409 `ALREADY_PURCHASED` · 404 `SALE_NOT_FOUND` · 429 `RATE_LIMITED` |
| GET    | `/products/{productId}/stock` | Đọc từ Redis                                                | 200 `{productId, remaining}`                                                                           |
| GET    | `/orders?userId=`             | Đọc từ Postgres                                             | 200 list                                                                                               |
| GET    | `/admin/stats/{productId}`    | `remaining` (Redis), `buyers` (SCARD), `ordersInDb` (count) | 200                                                                                                    |

Lỗi trả theo dạng `ProblemDetail` (RFC 7807) qua `@RestControllerAdvice`.

### 3.6 Cấu trúc package

```
com.example.flashsale
├── FlashSaleApplication.java
├── config/        KafkaConfig, RedisConfig
├── api/           OrderController, AdminController, StockController, dto/, GlobalExceptionHandler
├── service/       OrderService, RateLimiter, StockService
├── messaging/     OrderCreatedEvent, OrderEventProducer,
│                  OrderPersistenceConsumer, NotificationConsumer, DltLoggingConsumer
└── persistence/   OrderEntity, OrderRepository
```

---

## 4. Các Phase triển khai

### Phase 1 — Khởi tạo project & hạ tầng

- [ ] Tạo project Maven Spring Boot với các dependency ở mục 1.
- [ ] Docker Compose trong `infra/` (mỗi service một thư mục `infra/kafka`, `infra/redis`, `infra/postgres`; `infra/docker-compose.yml` gộp tất cả): kafka (KRaft, single node, listener `PLAINTEXT://localhost:9092` cho host), redis, postgres, kafka-ui (port 8081), redisinsight (port 5540).
- [ ] `application.yml` trỏ tới các service local; profile `test` cho Testcontainers.
- [ ] Flyway migration `V1__init.sql`.
- [ ] Health check qua `/actuator/health`.

**DoD:** `docker compose -f infra/docker-compose.yml up -d` + `./mvnw spring-boot:run` khởi động không lỗi; health = UP; Kafka UI truy cập được.

### Phase 2 — Redis: tồn kho & rate limit

- [ ] `StockService` với Lua script (mục 3.2), map mã trả về sang exception nghiệp vụ.
- [ ] `RateLimiter` fixed window (INCR, EXPIRE 60s khi giá trị = 1).
- [ ] `AdminController` (`POST /admin/sales`), `StockController`.
- [ ] `OrderController` + `OrderService`: tạm thời chỉ reserve stock và trả 202 với `orderId` (chưa có Kafka).
- [ ] Test tích hợp: 200 thread đồng thời mua, stock = 50 → đúng 50 thành công, stock cuối = 0; cùng user mua 2 lần → lần 2 nhận 409.

**DoD:** test pass, không oversell.

### Phase 3 — Kafka producer & Order consumer

- [ ] `KafkaConfig`: topics, producer factory, consumer factory, container factory với `AckMode.MANUAL`.
- [ ] `OrderEventProducer`: gửi event và chờ kết quả (`send(...).get(timeout)`); nếu lỗi → bù trừ Redis (INCR stock, SREM buyer) và trả 503.
- [ ] `OrderPersistenceConsumer`: dedup Redis → insert DB → ack.
- [ ] `GET /orders?userId=`, `GET /admin/stats/{productId}`.
- [ ] Test tích hợp (Testcontainers): đặt hàng → trong ≤ 10s đơn xuất hiện trong DB (dùng Awaitility). Gửi trùng cùng một event 2 lần → DB chỉ có 1 bản ghi.

**DoD:** test pass; quan sát message trên Kafka UI.

### Phase 4 — Notification consumer, retry & DLT

- [ ] `NotificationConsumer` (group `notification-service`) log "Sending email to {userId} for order {orderId}".
- [ ] Error handler: retry 3 lần, backoff 1s, sau đó đẩy sang `orders.created.DLT`.
- [ ] `DltLoggingConsumer` log WARN.
- [ ] Test: user `fail-xyz` mua → message xuất hiện trong DLT; đơn hàng vẫn được lưu DB (vì 2 consumer group độc lập).

**DoD:** test pass; giải thích ngắn trong README vì sao Order consumer không bị ảnh hưởng.

### Phase 5 — Load test & README

- [ ] `load-test/flash-sale.js` (k6): setup gọi `POST /admin/sales` stock = 100; 1000 VU, mỗi VU một userId duy nhất, mỗi VU gọi `POST /orders` một lần. Đếm số 202 / 409 / 429.
- [ ] Script `scripts/verify.sh`: gọi `/admin/stats/{productId}` sau khi consumer xử lý xong, kiểm tra `remaining = 0`, `buyers = 100`, `ordersInDb = 100`.
- [ ] `README.md`: cách chạy, sơ đồ kiến trúc, bảng khái niệm đã áp dụng, kết quả load test, các trade-off (VD: Redis là nguồn sự thật cho stock; điều gì xảy ra nếu Redis restart).

**DoD:** k6 chạy xong, `verify.sh` pass: đúng 100 đơn, không oversell, không trùng.

---

## 5. Quy ước cho Claude Code

1. Làm đúng thứ tự Phase; **dừng sau mỗi Phase** và tóm tắt những gì đã làm + cách kiểm tra.
2. Chạy `./mvnw test` trước khi báo hoàn thành một Phase.
3. Không thêm tính năng ngoài phạm vi ở mục 0. Ưu tiên code đơn giản, dễ đọc hơn trừu tượng hoá.
4. Cấu hình (tên topic, giới hạn rate limit, TTL) đặt trong `application.yml`, bind qua `@ConfigurationProperties`.
5. Log ở mức INFO cho các bước chính của luồng (reserve, publish, consume, persist) để dễ quan sát khi demo.
6. Commit sau mỗi Phase với message dạng `phase-N: <mô tả>`.

---

## 6. Mở rộng sau này (không làm bây giờ)

- `ReservationExpired`: giữ hàng tạm bằng TTL, tự hoàn kho nếu không thanh toán (Redis keyspace notifications hoặc Kafka delayed topic).
- Transactional Outbox thay cho bù trừ Redis khi publish lỗi.
- Virtual waiting room bằng Redis Sorted Set.
- Metrics Micrometer + Prometheus/Grafana (consumer lag, tỉ lệ 409/429).
