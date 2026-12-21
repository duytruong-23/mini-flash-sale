# Redis

Source: [`application.yml` lines 21–24](../../src/main/resources/application.yml)

```yaml
  data:
    redis:
      host: localhost
      port: ${REDIS_PORT:6379}
```

Used by: `StockService` (stock counter and buyer set, through the Lua scripts in `RedisConfig`), `RateLimiter` (`rl:*` counters), `OrderPersistenceConsumer` (`processed:order:*` dedup keys), and the `redis` health check.

## Line by line

| Line | Property | Value | Meaning |
|------|----------|-------|---------|
| 21 | `spring.data` | — | Spring Data settings. |
| 22 | `spring.data.redis` | — | Redis connection. Spring Boot builds a `LettuceConnectionFactory` from it, then the `StringRedisTemplate` that the services inject. |
| 23 | `spring.data.redis.host` | `localhost` | Redis host. **Default: `localhost`**, so the line only makes it explicit. |
| 24 | `spring.data.redis.port` | `${REDIS_PORT:6379}` | Redis port. It's a placeholder: if the environment variable `REDIS_PORT` is set, its value is used; otherwise `6379` (Redis's standard port, also Boot's default). |

## Why `REDIS_PORT`

On some machines another Redis already uses 6379. The compose file [`infra/redis/docker-compose.yml`](../../infra/redis/docker-compose.yml) maps `${REDIS_PORT:-6379}:6379`, so one variable moves both sides:

```powershell
$env:REDIS_PORT = "6380"; docker compose -f infra/docker-compose.yml up -d
```

```powershell
$env:REDIS_PORT = "6380"; ./mvnw spring-boot:run
```

Set it in both shells, or the app connects to the wrong Redis.

## Related settings left at their defaults

| Property | Default | Note |
|----------|---------|------|
| `spring.data.redis.database` | `0` | Logical database index. |
| `spring.data.redis.password` | none | The local Redis has no auth. |
| `spring.data.redis.timeout` | Lettuce default (60 s) | How long one command may take before it fails. A low value (for example `500ms`) would make the order path fail fast if Redis hangs. |
| `spring.data.redis.client-type` | `lettuce` | Lettuce is thread-safe, so one shared connection serves all request threads. No pool is configured. |

Redis in compose has no persistence (GAPS G11): restarting the container loses stock, buyers and rate-limit counters.
