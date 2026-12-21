# Topics, publish timeout, dedup and notification retry

Source: [`application.yml` lines 51–58](../../src/main/resources/application.yml)

```yaml
  kafka:
    orders-topic: orders.created
    dlt-topic: orders.created.DLT
    partitions: 3
    send-timeout: 5s
    dedup-ttl: 24h
    notification-retries: 3
    notification-backoff: 1s
```

These are project properties under `flashsale.kafka`, not Spring Boot's `spring.kafka` (see [kafka-producer.md](kafka-producer.md) and [kafka-consumer.md](kafka-consumer.md)). They're bound to `FlashSaleProperties.Kafka` ([`FlashSaleProperties.java`](../../src/main/java/com/example/flashsale/config/FlashSaleProperties.java)). Each YAML value equals its `@DefaultValue`.

## Line by line

| Line | Property | Value | Used in | Meaning |
|------|----------|-------|---------|---------|
| 51 | `flashsale.kafka` | — | — | The `kafka` record. |
| 52 | `orders-topic` | `orders.created` | `KafkaConfig.ordersTopic` (creates it), `OrderEventProducer` (sends to it), `@KafkaListener(topics = "${flashsale.kafka.orders-topic}")` on `OrderPersistenceConsumer` and `NotificationConsumer` | Topic of `OrderCreatedEvent`, keyed by `userId`. |
| 53 | `dlt-topic` | `orders.created.DLT` | `KafkaConfig.ordersDltTopic` (creates it), the `DeadLetterPublishingRecoverer` (sends to it), `DltLoggingConsumer` (reads it) | Dead-letter topic: events the notification consumer failed on after all retries. The `.DLT` suffix is Spring Kafka's naming convention. |
| 54 | `partitions` | `3` | Both `NewTopic` beans | Partition count of **both** topics. One group can have at most 3 consumers working in parallel. The DLT must have at least as many partitions as the source, because the recoverer writes a failed record to the **same partition number** (GAPS G10). Both topics have `replicas(1)` in code, since there's one broker. |
| 55 | `send-timeout` | `5s` | `OrderEventProducer.publish` | How long an order request waits for the broker to confirm the event (`future.get(timeout)`). After that the request fails and the reserved stock is released. Add `max.block.ms` (3 s) for the worst case of 8 s. A timeout doesn't prove the event wasn't written (GAPS G2). |
| 56 | `dedup-ttl` | `24h` | `OrderPersistenceConsumer` | TTL of the Redis key `processed:order:{orderId}`, set with `SETNX` before the insert. If the same event is delivered again within 24 h, it's skipped without touching the database. After 24 h the `UNIQUE(order_id)` constraint still prevents a duplicate row. Setting the key **before** the insert can lose an order if the insert fails (GAPS G1). |
| 57 | `notification-retries` | `3` | `KafkaConfig.notificationContainerFactory` → `FixedBackOff` | Retries **after** the first failed attempt. 3 means up to 4 attempts in total. Then the record goes to the DLT and the consumer moves on. |
| 58 | `notification-backoff` | `1s` | Same `FixedBackOff` | Pause between those attempts. |

## Retry timeline of one failing notification

```
t=0s  attempt 1 fails
t=1s  attempt 2 fails   (retry 1)
t=2s  attempt 3 fails   (retry 2)
t=3s  attempt 4 fails   (retry 3)
      → published to orders.created.DLT, same partition → offset committed → next record
```

Retries run on the consumer thread, so the partition is blocked for about 3 s. A large `retries × backoff` that goes over `max.poll.interval.ms` (5 min) would make the broker think the consumer died.

Only the notification consumer uses these two values. The persistence consumer's `orderContainerFactory` has no error handler of its own, so Spring Kafka's default applies: about 10 attempts with no pause, then the record is logged and skipped (GAPS G6).

## Changing values

- **Topic names**: `NewTopic` creates the new topics at startup. The old ones stay in the broker until deleted, and consumer groups start on the new topic from `earliest`.
- **`partitions`**: `KafkaAdmin` creates missing topics and can **increase** partitions on existing ones, never decrease them. More partitions change which partition a `userId` hashes to.
