# Actuator (health and info endpoints)

Source: [`application.yml` lines 60–67](../../src/main/resources/application.yml)

```yaml
management:
  endpoints:
    web:
      exposure:
        include: health,info
  endpoint:
    health:
      show-details: always
```

Requires `spring-boot-starter-actuator` in [`pom.xml`](../../pom.xml). Checked by `FlashSaleApplicationTests.healthIsUp`.

## Line by line

| Line | Property | Value | Meaning |
|------|----------|-------|---------|
| 60 | `management` | — | Root of the Actuator settings. |
| 61 | `management.endpoints` | — | Settings for all endpoints. |
| 62 | `management.endpoints.web` | — | Endpoints served over HTTP, under `/actuator` on the app port (8080). |
| 63 | `management.endpoints.web.exposure` | — | Which endpoints are reachable over HTTP. |
| 64 | `management.endpoints.web.exposure.include` | `health,info` | Serves `/actuator/health` and `/actuator/info`. **Default: `health` only.** The others (`metrics`, `env`, `loggers`, …) exist but aren't reachable over HTTP. `*` would expose all of them. |
| 65 | `management.endpoint` | — | Settings of individual endpoints (singular `endpoint`). |
| 66 | `management.endpoint.health` | — | The health endpoint. |
| 67 | `management.endpoint.health.show-details` | `always` | Shows each health check in the response, not only the overall status. **Default: `never`.** Other value: `when-authorized`. |

## What `/actuator/health` returns

```json
{
  "status": "UP",
  "components": {
    "db":        { "status": "UP", "details": { "database": "PostgreSQL", ... } },
    "redis":     { "status": "UP", "details": { "version": "7.x" } },
    "diskSpace": { "status": "UP", ... },
    "ping":      { "status": "UP" },
    "ssl":       { "status": "UP", ... }
  }
}
```

With the default `show-details: never` the response is only `{"status":"UP"}`.

No line in the YAML lists the components. Spring Boot adds a health indicator for each supported bean it finds:

| Component | Added because | Checks |
|-----------|---------------|--------|
| `db` | a `DataSource` exists (see [datasource-jpa.md](datasource-jpa.md)) | runs a validation query on PostgreSQL |
| `redis` | a `RedisConnectionFactory` exists (see [redis.md](redis.md)) | Redis answers |
| `diskSpace` | always | free disk space above 10 MB |
| `ping` | always | always `UP` |
| `ssl` | always | SSL certificates are valid (there are none here) |

The top-level `status` is the worst of the components: one `DOWN` makes the whole response `DOWN` with HTTP **503**.

**Kafka has no health indicator** in Spring Boot, so a broker outage doesn't show here. Covering it would need a custom `HealthIndicator` bean.

To remove one check: `management.health.<name>.enabled: false`, for example `management.health.diskspace.enabled: false`.

## `/actuator/info`

It's exposed but returns `{}`. Boot's info contributors (`env`, `java`, `os`, `build`, `git`) are off or have no data. For example `management.info.java.enabled: true` would add the JVM version.

## Security note

`show-details: always` shows database and Redis details to anyone who can reach the port. That's fine for a local demo. In production use `when-authorized`, or move Actuator to a separate internal port with `management.server.port`.
