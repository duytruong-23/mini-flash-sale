# Kafka consumers

Source: [`application.yml` lines 39–45](../../src/main/resources/application.yml)

```yaml
    consumer:
      auto-offset-reset: earliest
      key-deserializer: org.apache.kafka.common.serialization.StringDeserializer
      value-deserializer: org.springframework.kafka.support.serializer.JacksonJsonDeserializer
      properties:
        spring.json.value.default.type: com.example.flashsale.messaging.OrderCreatedEvent
        spring.json.trusted.packages: com.example.flashsale.messaging
```

Spring Boot builds one `ConsumerFactory` from these lines. All three listeners share it:

| Listener | Group id | Topic | Container factory |
|----------|----------|-------|-------------------|
| `OrderPersistenceConsumer` | `order-service` | `orders.created` | `orderContainerFactory` |
| `NotificationConsumer` | `notification-service` | `orders.created` | `notificationContainerFactory` |
| `DltLoggingConsumer` | `dlt-logger` | `orders.created.DLT` | Boot's default `kafkaListenerContainerFactory` |

Each group id is set in its `@KafkaListener`, so `spring.kafka.consumer.group-id` isn't needed. Two groups on the same topic each receive every event.

## Line by line

| Line | Property | Value | Meaning |
|------|----------|-------|---------|
| 39 | `spring.kafka.consumer` | — | Consumer-only settings. |
| 40 | `spring.kafka.consumer.auto-offset-reset` | `earliest` | Where a group starts when it has **no committed offset** (its first start, or after its offsets expire). `earliest` = from the oldest record still in the topic. **Default: `latest`** = only records produced after the consumer joins. With `latest`, events published before a group's first start would never be stored or notified. Once a group has committed offsets, this setting has no effect. |
| 41 | `spring.kafka.consumer.key-deserializer` | `StringDeserializer` | Reads the key (`userId`) back as a string. Pair of the producer's `StringSerializer`. |
| 42 | `spring.kafka.consumer.value-deserializer` | `JacksonJsonDeserializer` | Reads the JSON value with Jackson 3. Pair of the producer's `JacksonJsonSerializer`. |
| 43 | `spring.kafka.consumer.properties` | — | Free-form map passed to the consumer and its deserializers. |
| 44 | `…properties.spring.json.value.default.type` | `com.example.flashsale.messaging.OrderCreatedEvent` | The class the JSON is turned into. It's needed because the producer sends no `__TypeId__` header (`spring.json.add.type.headers: false`), so the deserializer can't learn the type from the record. All three topics carry the same event type, so one default is enough. |
| 45 | `…properties.spring.json.trusted.packages` | `com.example.flashsale.messaging` | Packages the deserializer may instantiate when a record **does** carry a type header. It's a guard: a crafted header can't make the app create an arbitrary class. The default trusts only `java.util` and `java.lang`. Use `*` to trust everything (not recommended). |

## Configured in Java, not YAML

[`KafkaConfig`](../../src/main/java/com/example/flashsale/config/KafkaConfig.java) adds what the YAML can't express per listener:

- **`orderContainerFactory`**: `AckMode.MANUAL`. The offset is committed only when `OrderPersistenceConsumer` calls `ack.acknowledge()`, after the order is saved (or recognised as a duplicate).
- **`notificationContainerFactory`**: a `DefaultErrorHandler` that retries a failing record, then publishes it to the DLT. The retry count and pause come from `flashsale.kafka.notification-*` (see [flashsale-kafka.md](flashsale-kafka.md)).
- **Topics** `orders.created` and `orders.created.DLT`: `NewTopic` beans, created at startup by Boot's `KafkaAdmin`.

## Related settings left at their defaults

| Property | Default | Note |
|----------|---------|------|
| `enable.auto.commit` | `false` (set by Spring Kafka) | The listener container commits, not the Kafka client. |
| `spring.kafka.listener.ack-mode` | `BATCH` | Used by the notification and DLT listeners: offsets are committed after each poll's records are processed. |
| `spring.kafka.listener.concurrency` | `1` | One consumer thread per listener. Up to `partitions` (3) would be useful. |
| `max.poll.records` | `500` | Records returned by one poll. |
| `max.poll.interval.ms` | `300000` | If one poll's records take longer than this, the broker assumes the consumer died and rebalances. |

There is no `ErrorHandlingDeserializer`: a record that can't be deserialized fails inside the poll, before any listener code runs, and the consumer fails on it in a loop (GAPS G7).
