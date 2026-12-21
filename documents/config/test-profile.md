# Integration-test configuration

Source: [`src/test/resources/application-test.yml`](../../src/test/resources/application-test.yml) and [`TestcontainersConfiguration`](../../src/test/java/com/example/flashsale/TestcontainersConfiguration.java)

```yaml
# Profile for integration tests. Connection details (datasource, Redis, Kafka) are
# injected from Testcontainers via @ServiceConnection — see TestcontainersConfiguration.
logging:
  level:
    org.testcontainers: INFO
    org.apache.kafka: WARN
```

## How it's loaded

[`AbstractIntegrationTest`](../../src/test/java/com/example/flashsale/AbstractIntegrationTest.java) has `@ActiveProfiles("test")`, so Spring loads `application.yml` **and then** `application-test.yml` on top of it. A key in the test file overrides the same key in the main file. Every key not in the test file, including all `flashsale.*` values, keeps its `application.yml` value.

## Line by line

| Line | Property | Value | Meaning |
|------|----------|-------|---------|
| 1–2 | *(comment)* | — | Explains why the file has no connection settings. |
| 3 | `logging` | — | Logging settings. |
| 4 | `logging.level` | — | Log level per logger (package) name. |
| 5 | `logging.level.org.testcontainers` | `INFO` | Shows container start-up (image pull, container started, port mapping) without debug noise. |
| 6 | `logging.level.org.apache.kafka` | `WARN` | Hides the Kafka clients' INFO logs (full config dumps, rebalances, metadata), which would bury the test output. Warnings and errors still show. |

The rest of the app keeps Boot's default level, `INFO`.

## Connection settings come from containers, not YAML

`TestcontainersConfiguration` starts three containers, each marked `@ServiceConnection`:

| Container | Image | Replaces |
|-----------|-------|----------|
| `PostgreSQLContainer` | `postgres:16-alpine` | `spring.datasource.url`, `username`, `password` |
| `GenericContainer` named `redis` | `redis:7-alpine` | `spring.data.redis.host`, `port` |
| `KafkaContainer` | `apache/kafka:3.8.0` | `spring.kafka.bootstrap-servers` |

`@ServiceConnection` makes Spring Boot build a `ConnectionDetails` bean from each running container (random host port, generated credentials). Those beans take priority over the `localhost` values in `application.yml`, so the tests never touch the local Docker stack or `REDIS_PORT`. `GenericContainer` needs `name = "redis"` because Boot can't tell from a generic image what service it runs.

The images match `infra/` (Postgres 16, Redis 7, Kafka 3.8.0), so tests and local runs use the same versions.

## One context for all tests

Every integration test extends `AbstractIntegrationTest` with identical annotations. Spring therefore caches **one** application context, and the three containers start once per test run, not once per class. Tests keep their data apart by using a new `productId` / `userId` each time.
