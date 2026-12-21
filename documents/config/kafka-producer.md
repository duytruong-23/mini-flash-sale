# Kafka broker address and producer

Source: [`application.yml` lines 26–38](../../src/main/resources/application.yml)

```yaml
  kafka:
    bootstrap-servers: localhost:9092
    producer:
      acks: all
      key-serializer: org.apache.kafka.common.serialization.StringSerializer
      value-serializer: org.springframework.kafka.support.serializer.JacksonJsonSerializer
      properties:
        enable.idempotence: true
        max.block.ms: 3000
        spring.json.add.type.headers: false
```

Spring Boot builds a `ProducerFactory` and a `KafkaTemplate<String, Object>` from these lines. Used by: `OrderEventProducer` (publishes `OrderCreatedEvent` to `orders.created`) and the `DeadLetterPublishingRecoverer` in `KafkaConfig` (publishes failed records to the DLT).

## Line by line

| Line | Property | Value | Meaning |
|------|----------|-------|---------|
| 26 | `spring.kafka` | — | Kafka settings shared by producer, consumers and admin client. |
| 27 | `spring.kafka.bootstrap-servers` | `localhost:9092` | Brokers the clients contact first to learn the cluster layout. Matches the `PLAINTEXT://localhost:9092` advertised listener in `infra/kafka/docker-compose.yml` (containers such as Kafka UI use `INTERNAL://kafka:29092` instead). Applies to the producer, consumers and `KafkaAdmin`. |
| 28 | `spring.kafka.producer` | — | Producer-only settings. |
| 29 | `spring.kafka.producer.acks` | `all` | The broker confirms a write only after every in-sync replica has it. With one local broker that's the same as `1`, but it's the right setting for a real cluster: an order event the API answered `202` for must not be lost if the leader dies. Kafka 3.x clients already default to `all`; the line makes it explicit. |
| 30 | `spring.kafka.producer.key-serializer` | `StringSerializer` | The record key (the `userId`) is sent as a UTF-8 string. Kafka hashes the key to choose the partition, so all events of one user land in the same partition, in order. |
| 31 | `spring.kafka.producer.value-serializer` | `JacksonJsonSerializer` | The value (`OrderCreatedEvent`) is written as JSON with Jackson 3. It's the Spring Kafka 4 serializer; the older `JsonSerializer` is the Jackson 2 version. |
| 32 | `spring.kafka.producer.properties` | — | A free-form map passed straight to the Kafka client, for settings Boot has no dedicated property for. Keys keep Kafka's dotted names. |
| 33 | `…properties.enable.idempotence` | `true` | The producer adds a producer ID and sequence number to each batch, so if it retries a send the broker drops the duplicate. Retries can't create two copies of the same event in a partition. Requires `acks=all` (startup fails otherwise). Also a Kafka 3.x default, set explicitly. |
| 34–35 | *(comment)* | — | Says why the next line exists. |
| 36 | `…properties.max.block.ms` | `3000` | How long `kafkaTemplate.send()` may block **before** the record is queued: waiting for topic metadata or for free buffer space. **Default: 60000 (60 s).** When the broker is down, metadata never arrives; without this line every order request would hang for 60 s. |
| 37 | *(comment)* | — | Says why the next line exists. |
| 38 | `…properties.spring.json.add.type.headers` | `false` | Read by the JSON serializer, not by Kafka. By default the serializer adds a `__TypeId__` header with the Java class name. It's turned off so consumers don't depend on the producer's class names; they use a fixed target type instead (see [kafka-consumer.md](kafka-consumer.md), line 44). |

## Worst-case time of one order request

`OrderEventProducer.publish` waits on the send result for `flashsale.kafka.send-timeout` (5 s, see [flashsale-kafka.md](flashsale-kafka.md)). Before that, `send()` itself can block for `max.block.ms` (3 s). Worst case: **3 s + 5 s = 8 s**, then the request fails, the stock is released, and the API returns an error.

A timeout doesn't prove the event wasn't written (GAPS G2).

## Related settings left at their defaults

| Property | Default | Note |
|----------|---------|------|
| `retries` | `Integer.MAX_VALUE` | Retries are bounded by `delivery.timeout.ms`, not by a count. |
| `delivery.timeout.ms` | `120000` | Total time the client keeps retrying one record. Longer than `send-timeout`, so the app gives up first while the client may still deliver it (GAPS G2). |
| `linger.ms` | `5` (kafka-clients 4.x, used here) | How long the producer waits to fill a batch. |
| `spring.kafka.producer.client-id` | generated | Name shown in broker logs and metrics. |
