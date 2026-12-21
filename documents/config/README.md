# Configuration reference

This folder explains every property in the app's config files, line by line. Each file covers one component.

| File | Component | Properties | Lines in `application.yml` |
|------|-----------|------------|----------------------------|
| [server.md](server.md) | Embedded Tomcat, app name | `server.tomcat.*`, `spring.application.name` | 1–9 |
| [datasource-jpa.md](datasource-jpa.md) | PostgreSQL, JPA/Hibernate, Flyway | `spring.datasource.*`, `spring.jpa.*` | 11–19 |
| [redis.md](redis.md) | Redis connection | `spring.data.redis.*` | 21–24 |
| [kafka-producer.md](kafka-producer.md) | Kafka broker address, producer | `spring.kafka.bootstrap-servers`, `spring.kafka.producer.*` | 26–38 |
| [kafka-consumer.md](kafka-consumer.md) | Kafka consumers | `spring.kafka.consumer.*` | 39–45 |
| [rate-limit.md](rate-limit.md) | Per-user rate limiter | `flashsale.rate-limit.*` | 47–50 |
| [flashsale-kafka.md](flashsale-kafka.md) | Topics, timeouts, dedup, retry/DLT | `flashsale.kafka.*` | 51–58 |
| [actuator.md](actuator.md) | Health and info endpoints | `management.*` | 60–67 |
| [test-profile.md](test-profile.md) | Integration-test overrides | `application-test.yml`, Testcontainers | — |

## Config files

- [`src/main/resources/application.yml`](../../src/main/resources/application.yml): the only runtime config. It targets the local Docker stack in `infra/` (Postgres 5432, Redis 6379, Kafka 9092).
- [`src/test/resources/application-test.yml`](../../src/test/resources/application-test.yml): loaded on top of it when the `test` profile is active (every integration test, through `AbstractIntegrationTest`).

## Two kinds of properties

1. **Spring Boot properties** (`server.*`, `spring.*`, `management.*`). Spring Boot's auto-configuration reads them and builds the beans (`DataSource`, `StringRedisTemplate`, `KafkaTemplate`, …). The project has no code for these beans.
2. **Project properties** (`flashsale.*`). They are bound to the record [`FlashSaleProperties`](../../src/main/java/com/example/flashsale/config/FlashSaleProperties.java), which `@ConfigurationPropertiesScan` on `FlashSaleApplication` registers. Kebab-case keys map to camelCase fields (`max-requests` → `maxRequests`). Every field has a `@DefaultValue` equal to the value in the YAML, so deleting a `flashsale.*` line changes nothing.

Some Kafka settings live in Java, not YAML: the topics and the two listener container factories in [`KafkaConfig`](../../src/main/java/com/example/flashsale/config/KafkaConfig.java). They are described in the Kafka files.

## Value formats

- **Durations** (`60s`, `5s`, `24h`, `1s`): Spring accepts `ms`, `s`, `m`, `h`, `d` suffixes or ISO-8601 (`PT60S`). A bare number is read as **milliseconds**.
- **`${NAME:default}`**: a placeholder. Spring uses the environment variable or system property `NAME` if it exists, otherwise `default`. Only `REDIS_PORT` uses this.

## Overriding a value without editing the file

Highest priority first:

1. Command-line argument: `./mvnw spring-boot:run -Dspring-boot.run.arguments="--flashsale.rate-limit.max-requests=10"`
2. Environment variable, with relaxed binding (uppercase, `.` → `_`, dashes removed): `FLASHSALE_RATELIMIT_MAXREQUESTS=10`, `SPRING_DATASOURCE_PASSWORD=...`
3. A profile file (`application-<profile>.yml`) when that profile is active
4. `application.yml`
5. `@DefaultValue` in `FlashSaleProperties` / Spring Boot's built-in defaults

Map keys that contain dots, such as `spring.kafka.producer.properties.max.block.ms`, don't survive the environment-variable mapping well. Use a command-line argument for those: `--spring.kafka.producer.properties[max.block.ms]=5000`.
