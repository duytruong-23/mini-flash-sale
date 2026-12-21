# Rate limiter

Source: [`application.yml` lines 47–50](../../src/main/resources/application.yml)

```yaml
flashsale:
  rate-limit:
    max-requests: 5
    window: 60s
```

Bound to `FlashSaleProperties.RateLimit` ([`FlashSaleProperties.java`](../../src/main/java/com/example/flashsale/config/FlashSaleProperties.java)). Used by [`RateLimiter`](../../src/main/java/com/example/flashsale/service/RateLimiter.java), which `OrderService` calls first, before touching stock.

## Line by line

| Line | Property | Value | Java default | Meaning |
|------|----------|-------|--------------|---------|
| 47 | `flashsale` | — | — | Root of the project's own properties (`@ConfigurationProperties("flashsale")`). |
| 48 | `flashsale.rate-limit` | — | — | The `rateLimit` record. |
| 49 | `flashsale.rate-limit.max-requests` | `5` | `5` | Order requests one user may make per window. The 6th and later get **HTTP 429** with error code `RATE_LIMITED`. |
| 50 | `flashsale.rate-limit.window` | `60s` | `60s` | Window length. It's also the TTL of the counter key. |

The YAML values equal the `@DefaultValue`s, so deleting these lines changes nothing.

## How the two values are used

```
windowIndex = now.epochSecond / window.seconds      // 60s window → the current epoch minute
key         = "rl:{userId}:{windowIndex}"
count       = INCR key                               // first request in the window also sets EXPIRE key window
count > max-requests  →  429 RATE_LIMITED
```

- It's a **fixed** window, not sliding: the counter resets at each window boundary. A user can send 5 requests at second 59 and 5 more at second 60, so 10 in about one second.
- Every request is counted, including rejected ones and ones that fail later (sold out, already bought).
- `INCR` and `EXPIRE` aren't atomic (GAPS G9). The worst case is a key left without a TTL, not a user locked out, because the next window uses a new key.
- The k6 load test gives each virtual user its own `userId`, so it never triggers 429 (GAPS G8).

## Caveat

`window` must be **at least 1 second**. `RateLimiter` divides by `window.toSeconds()`, so a value such as `500ms` gives 0 and every request fails with an `ArithmeticException`. A bare number is read as milliseconds (`window: 60` means 60 ms), so always write the unit. Nothing checks this at startup (GAPS G13).

## Overriding

```powershell
./mvnw spring-boot:run "-Dspring-boot.run.arguments=--flashsale.rate-limit.max-requests=100"
```

Or with an environment variable: `FLASHSALE_RATELIMIT_MAXREQUESTS=100`, `FLASHSALE_RATELIMIT_WINDOW=30s`.
