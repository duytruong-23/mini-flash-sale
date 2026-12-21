# PostgreSQL, JPA/Hibernate and Flyway

Source: [`application.yml` lines 11–19](../../src/main/resources/application.yml)

```yaml
  datasource:
    url: jdbc:postgresql://localhost:5432/flashsale
    username: flashsale
    password: flashsale

  jpa:
    open-in-view: false
    hibernate:
      ddl-auto: validate
```

Used by: `OrderPersistenceConsumer` (writes `orders`), `OrderRepository`, the order-status API, Flyway, and the `db` health check.

## Datasource, line by line

| Line | Property | Value | Meaning |
|------|----------|-------|---------|
| 11 | `spring.datasource` | — | The JDBC connection Spring Boot builds into a `DataSource` bean (a HikariCP pool). |
| 12 | `spring.datasource.url` | `jdbc:postgresql://localhost:5432/flashsale` | JDBC URL: the `postgresql` driver, host `localhost`, port `5432`, database `flashsale`. The driver class is inferred from the URL, so `driver-class-name` isn't needed. Matches `infra/postgres/docker-compose.yml` (port `5432:5432`, `POSTGRES_DB: flashsale`). |
| 13 | `spring.datasource.username` | `flashsale` | Database user. Matches `POSTGRES_USER` in compose. |
| 14 | `spring.datasource.password` | `flashsale` | Password. Matches `POSTGRES_PASSWORD` in compose. It's a local-only value in plain text; outside local, pass it as `SPRING_DATASOURCE_PASSWORD`. |

### Pool settings left at HikariCP defaults

| Property | Default | Note |
|----------|---------|------|
| `spring.datasource.hikari.maximum-pool-size` | `10` | At most 10 open connections. Only the Kafka consumers and the order-status API use the database; the hot order path (Redis + Kafka) doesn't touch it. |
| `spring.datasource.hikari.connection-timeout` | `30s` | How long a caller waits for a free connection before an error. |

## JPA, line by line

| Line | Property | Value | Meaning |
|------|----------|-------|---------|
| 16 | `spring.jpa` | — | JPA/Hibernate settings (`spring-boot-starter-data-jpa`). |
| 17 | `spring.jpa.open-in-view` | `false` | Turns off the "Open Session in View" pattern. **Default: `true`**, and Boot logs a warning at startup when it's left implicit. With `true`, every web request holds a Hibernate session, and so possibly a DB connection, until the response is written. With `false`, a session lives only inside a repository call or `@Transactional` method. That keeps connections free under load. The trade-off: lazy-loaded relations can't be read in the controller (there are none here). |
| 18 | `spring.jpa.hibernate` | — | Hibernate-specific settings. |
| 19 | `spring.jpa.hibernate.ddl-auto` | `validate` | At startup Hibernate **compares** the `@Entity` mappings (`OrderEntity`) with the real tables and fails to start on a mismatch. It never changes the schema. Other values: `none` (no check), `update` / `create` / `create-drop` (Hibernate changes the schema; not used, because Flyway owns it). Boot's default is `create-drop` for embedded databases and `none` otherwise. |

## Flyway (no properties, all defaults)

Flyway has no lines in `application.yml`. Adding `spring-boot-starter-flyway` and `flyway-database-postgresql` to `pom.xml` is enough. The defaults that apply:

| Property | Default | Effect here |
|----------|---------|-------------|
| `spring.flyway.enabled` | `true` | Migrations run at every startup. |
| `spring.flyway.locations` | `classpath:db/migration` | Runs [`V1__init.sql`](../../src/main/resources/db/migration/V1__init.sql), which creates `orders` with `UNIQUE(order_id)` and `UNIQUE(user_id, product_id)`. |
| datasource | same as `spring.datasource.*` | Flyway uses the same connection. |

Boot runs Flyway **before** Hibernate starts. So `ddl-auto: validate` always checks the schema after the migrations are applied. Flyway records what it applied in the `flyway_schema_history` table; `FlashSaleApplicationTests.flywayCreatesOrdersTable` checks it.

To change the schema, add `V2__....sql`. Never edit `V1__init.sql`: Flyway would refuse to start because its checksum no longer matches.
