# LEARNINGS — Kiến thức thu được từ Mini Flash Sale

> Đi kèm với `PLAN.md`. Sau mỗi Phase, đọc phần tương ứng, tự trả lời các câu hỏi kiểm tra, và ghi chú lại những gì bạn quan sát được thực tế (mục "Ghi chú của tôi").

---

## Phase 1 — Khởi tạo project & hạ tầng

### Kiến thức chính
- **Kafka KRaft mode**: Kafka tự quản lý metadata bằng Raft quorum (controller), không cần Zookeeper nữa (Zookeeper bị loại bỏ hoàn toàn từ Kafka 4.0). Một node có thể đóng cả hai vai trò `broker` + `controller`.
- **Listeners & advertised listeners**: `listeners` là địa chỉ broker bind; `advertised.listeners` là địa chỉ broker *trả về cho client*. Cấu hình sai là lỗi phổ biến nhất khi chạy Kafka trong Docker (client kết nối được lần đầu, sau đó bị trả về hostname không truy cập được).
- **Redis** là single-threaded khi thực thi lệnh → mỗi lệnh (và mỗi Lua script) là atomic.
- **Flyway**: quản lý schema bằng migration có version (`V1__...sql`), chạy tự động khi app khởi động.
- **Spring Boot auto-configuration**: chỉ cần khai báo `spring.kafka.*`, `spring.data.redis.*`, `spring.datasource.*` là có sẵn `KafkaTemplate`, `StringRedisTemplate`, `DataSource`.
- **Actuator health**: tổng hợp trạng thái Redis, DB (và các health indicator khác) qua `/actuator/health`.

### Tự kiểm tra
1. Vì sao client trên máy host không kết nối được Kafka nếu `advertised.listeners` để là tên container?
2. KRaft khác gì Zookeeper về mặt kiến trúc?
3. Flyway làm gì nếu bạn sửa nội dung một file migration đã chạy?

### Bẫy thường gặp
- Port conflict (5432, 6379, 9092) với service đã cài sẵn trên máy.
- Quên `flyway-database-postgresql` với Flyway bản mới → lỗi "Unsupported Database".

---

## Phase 2 — Redis: tồn kho & rate limit

### Kiến thức chính
- **Race condition check-then-act**: `GET stock` rồi `DECR` ở 2 lệnh riêng → hai request cùng thấy stock = 1 → oversell. Đây là lý do cần thao tác atomic.
- **Lua script trong Redis**: toàn bộ script chạy atomic, không lệnh nào chen vào giữa. Gom nhiều bước (check stock, check buyer, DECR, SADD) thành một đơn vị.
- So sánh các cách đảm bảo atomic trong Redis:

  | Cách | Ưu | Nhược |
  |---|---|---|
  | `DECR` đơn lẻ, kiểm tra kết quả < 0 rồi `INCR` lại | Đơn giản | Không kết hợp được nhiều điều kiện |
  | `WATCH/MULTI/EXEC` (optimistic lock) | Không cần Lua | Retry nhiều khi tranh chấp cao |
  | Lua script | Atomic, nhiều điều kiện, 1 round-trip | Script chạy lâu sẽ block Redis |
  | Distributed lock (Redisson) | Bảo vệ đoạn logic dài | Chậm, phức tạp, không cần thiết ở đây |
- **Redis data structures**: String (counter), Set (`SADD`/`SISMEMBER` để kiểm tra user đã mua), TTL (`EXPIRE`).
- **Rate limiting fixed window**: `INCR` key theo phút + `EXPIRE`. Biết thêm các thuật toán khác: sliding window log (Sorted Set), sliding window counter, token bucket, leaky bucket.
- **Test concurrency**: dùng `ExecutorService` + `CountDownLatch` để bắn đồng thời và kiểm chứng bất biến (invariant): `số thành công == stock ban đầu`.

### Tự kiểm tra
1. Viết lại luồng mua hàng không dùng Lua → chỉ ra chính xác chỗ oversell xảy ra.
2. Fixed window có nhược điểm gì ở ranh giới giữa hai phút? (gợi ý: burst gấp đôi)
3. Vì sao không nên đặt logic nặng hoặc vòng lặp lớn trong Lua script?

### Bẫy thường gặp
- `RedisTemplate` mặc định dùng JDK serializer → key/value bị mã hoá khó đọc. Dùng `StringRedisTemplate`.
- Kiểu trả về của Lua: số nguyên Lua → `Long` trong Java.

---

## Phase 3 — Kafka producer & Order consumer

### Kiến thức chính
- **Topic, partition, offset**: partition là đơn vị song song và đơn vị đảm bảo thứ tự. Thứ tự chỉ được đảm bảo *trong một partition*.
- **Message key**: cùng key → cùng partition → giữ thứ tự cho cùng user. Chọn key ảnh hưởng tới phân tải (key = productId sẽ dồn mọi thứ vào 1 partition → hot partition).
- **Producer reliability**: `acks=all` (chờ mọi ISR xác nhận), `enable.idempotence=true` (chống trùng do producer retry, giữ thứ tự).
- **Consumer group**: mỗi partition chỉ được gán cho 1 consumer trong group → số consumer hữu ích tối đa = số partition. Rebalance xảy ra khi consumer join/leave.
- **Delivery semantics**:
  - *At-most-once*: commit offset trước khi xử lý → có thể mất message.
  - *At-least-once*: xử lý xong mới commit → có thể trùng → **consumer phải idempotent**. (Dự án này dùng cách này.)
  - *Exactly-once*: Kafka transactions, chỉ trọn vẹn khi đọc và ghi đều là Kafka.
- **Manual ack** (`AckMode.MANUAL`): chủ động quyết định khi nào commit offset.
- **Idempotent consumer**: Redis `SET NX` (nhanh, có thể mất khi Redis restart) + unique constraint DB (nguồn sự thật cuối cùng).
- **Dual-write problem**: ghi Redis + publish Kafka không nằm trong một transaction. Giải pháp tạm: bù trừ (compensation). Giải pháp chuẩn: **Transactional Outbox** hoặc CDC.
- **Async API pattern**: trả `202 Accepted` + `orderId`, client tra cứu trạng thái sau → eventual consistency.

### Tự kiểm tra
1. Nếu consumer crash sau khi ghi DB nhưng trước khi ack, chuyện gì xảy ra khi khởi động lại? Hệ thống của bạn xử lý thế nào?
2. Tăng lên 5 instance consumer trong khi topic có 3 partition → điều gì xảy ra?
3. Kịch bản nào khiến bước bù trừ Redis cũng thất bại? Outbox giải quyết thế nào?
4. Vì sao chọn key = userId thay vì productId?

### Bẫy thường gặp
- JSON deserializer báo lỗi "trusted packages" → cấu hình `spring.json.trusted.packages`.
- Message "poison pill" không deserialize được làm consumer kẹt vòng lặp → dùng `ErrorHandlingDeserializer`.
- Quên ack trong nhánh xử lý trùng → message bị đọc lại mãi.

---

## Phase 4 — Notification consumer, retry & DLT

### Kiến thức chính
- **Nhiều consumer group trên cùng topic**: mỗi group có offset riêng → mỗi group nhận *toàn bộ* message. Đây là mô hình pub/sub của Kafka (khác queue truyền thống). Lỗi ở notification không ảnh hưởng việc lưu đơn.
- **Retry có backoff** (`DefaultErrorHandler` + `FixedBackOff`/`ExponentialBackOff`): retry blocking trong cùng partition → message sau phải chờ.
- **Dead Letter Topic (DLT)**: sau khi hết retry, đẩy message lỗi sang topic riêng để không chặn partition; xử lý hoặc replay sau.
- **Retryable vs non-retryable exception**: lỗi tạm thời (timeout, mạng) nên retry; lỗi dữ liệu (validation, deserialize) nên vào DLT ngay (`addNotRetryableExceptions`).
- Biết thêm: **non-blocking retry** bằng `@RetryableTopic` (các topic `-retry-0`, `-retry-1`... với delay tăng dần) cho phép message khác tiếp tục được xử lý.
- **Observability**: header của message trong DLT chứa exception, stacktrace, topic/partition/offset gốc. Xem trên Kafka UI.

### Tự kiểm tra
1. Blocking retry 3 lần × 1s ảnh hưởng thế nào tới throughput của partition chứa message lỗi?
2. Khi nào nên dùng `@RetryableTopic` thay vì `DefaultErrorHandler`?
3. Bạn sẽ replay message từ DLT như thế nào sau khi đã sửa lỗi?

### Bẫy thường gặp
- DLT mặc định gửi sang cùng số partition với topic gốc → DLT phải có số partition ≥ topic gốc.
- Retry vô hạn do cấu hình sai backoff → consumer lag tăng mãi.

---

## Phase 5 — Load test & README

### Kiến thức chính
- **Load test với k6**: VU (virtual user), iteration, `setup()`, `checks`, `thresholds`; đọc p95/p99 latency, throughput.
- **Kiểm chứng bất biến (invariant)** sau load: `remaining = 0`, `buyers = stock`, `ordersInDb = stock`, không trùng.
- **Consumer lag**: độ trễ giữa offset mới nhất và offset đã commit; phải đợi lag = 0 mới verify DB.
- **Redis là source of truth cho stock**: hiểu rủi ro khi Redis restart không có persistence (RDB snapshot / AOF), và cách khôi phục (tính lại từ DB).
- **Viết tài liệu trade-off**: ghi rõ quyết định, lý do, điểm yếu đã biết. Đây là kỹ năng được đánh giá cao khi phỏng vấn.

### Tự kiểm tra
1. Nút thắt cổ chai khi load test nằm ở đâu: Tomcat thread pool, Redis, hay Kafka producer?
2. Nếu Redis restart giữa đợt sale, dữ liệu nào mất và hậu quả là gì?
3. Làm thế nào đo consumer lag (CLI `kafka-consumer-groups.sh`, Kafka UI, Micrometer)?

---

## Tổng kết (Overall)

### Bản đồ kiến thức

| Nhóm | Khái niệm | Phase |
|---|---|---|
| **Redis** | Single-threaded & atomicity, Lua script, String/Set, TTL, `SET NX`, rate limiting | 1, 2, 3 |
| **Kafka cơ bản** | KRaft, topic/partition/offset, key & ordering, consumer group | 1, 3 |
| **Kafka tin cậy** | `acks=all`, idempotent producer, manual commit, at-least-once | 3 |
| **Xử lý lỗi** | Retry + backoff, DLT, retryable vs non-retryable, poison pill | 3, 4 |
| **Distributed systems** | Race condition, idempotency, dual-write, compensation, eventual consistency | 2, 3 |
| **Kiến trúc** | Async API (202), pub/sub nhiều consumer group, tách hot path (Redis) khỏi persistence (DB) | 3, 4 |
| **Spring** | Auto-config, `@KafkaListener`, `DefaultErrorHandler`, `@ConfigurationProperties`, ProblemDetail | tất cả |
| **Testing & vận hành** | Testcontainers, Awaitility, test concurrency, k6, consumer lag, Actuator | 2–5 |

### 5 bài học quan trọng nhất
1. **Kiểm tra rồi mới làm (check-then-act) không an toàn khi chạy đồng thời.** Phải gom vào một thao tác atomic (Lua) hoặc dùng ràng buộc ở tầng lưu trữ.
2. **At-least-once là mặc định thực tế** → mọi consumer phải idempotent.
3. **Ghi vào hai hệ thống là không atomic** → cần bù trừ, Outbox hoặc CDC; phải biết mình đang chấp nhận rủi ro gì.
4. **Partition key quyết định cả thứ tự lẫn phân tải.**
5. **Lỗi phải có lối thoát** (DLT); không để một message hỏng chặn cả hệ thống.

### Câu hỏi phỏng vấn bạn sẽ trả lời được sau project
- Làm sao chống overselling trong flash sale?
- Redis Pub/Sub khác Kafka thế nào? Khi nào dùng cái nào?
- Kafka đảm bảo thứ tự message ra sao?
- Giải thích at-most-once / at-least-once / exactly-once.
- Thiết kế consumer idempotent như thế nào?
- Dual-write problem là gì? Transactional Outbox giải quyết thế nào?
- Retry và DLT trong Kafka hoạt động thế nào?
- Thiết kế rate limiter bằng Redis.

### Bước tiếp theo gợi ý
- Thay bù trừ bằng **Transactional Outbox** (hoặc Debezium CDC).
- Thêm **giữ hàng tạm có TTL** + event `ReservationExpired`.
- Chuyển sang **non-blocking retry** (`@RetryableTopic`).
- Thêm **Micrometer + Prometheus + Grafana** để theo dõi consumer lag và tỉ lệ lỗi.
- Thử **Kafka transactions** (exactly-once) cho một luồng Kafka → Kafka.

---

## Ghi chú của tôi

| Phase | Điều quan sát được / vướng mắc / cách giải quyết |
|---|---|
| 1 | |
| 2 | |
| 3 | |
| 4 | |
| 5 | |
