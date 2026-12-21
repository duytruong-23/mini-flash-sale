# Server (embedded Tomcat) and application name

Source: [`application.yml` lines 1–9](../../src/main/resources/application.yml)

```yaml
server:
  tomcat:
    accept-count: 1000

spring:
  application:
    name: mini-flash-sale
```

## Line by line

| Line | Property | Value | Meaning |
|------|----------|-------|---------|
| 1 | `server` | — | Settings for the embedded web server (`spring-boot-starter-webmvc` uses Tomcat). |
| 2 | `server.tomcat` | — | Tomcat-specific settings. |
| 3–4 | *(comment)* | — | Says why the next line exists. |
| 5 | `server.tomcat.accept-count` | `1000` | Length of the queue for new TCP connections waiting to be accepted. Tomcat passes it to the OS as the listen socket's backlog. **Default: 100.** |
| 7 | `spring` | — | Root of the Spring Boot properties. |
| 8 | `spring.application` | — | Application identity. |
| 9 | `spring.application.name` | `mini-flash-sale` | Logical name of the app. Spring Boot prints it in every log line (`[mini-flash-sale]`) and observability tooling uses it as the service name. Nothing in the business code reads it. |

## Why `accept-count: 1000`

The k6 load test (`load-test/`) starts 1000 virtual users at once, so about 1000 TCP connections arrive in the same instant. Tomcat's acceptor thread takes them off the socket one at a time. Until it does, the connections wait in the OS backlog, which `accept-count` sizes. With the default of 100, the connections that don't fit are **refused** (the client sees `connection refused` or a reset), not slowed down. Raising it to 1000 lets the whole burst queue up.

The OS may cap the value. On Linux the backlog can't exceed `net.core.somaxconn`; Windows has its own limit. A value above the cap is silently reduced.

## Related settings left at their defaults

| Property | Default | Note |
|----------|---------|------|
| `server.port` | `8080` | Port for the API and `/actuator/*`. |
| `server.tomcat.threads.max` | `200` | Requests processed in parallel. Each order request blocks on a Kafka send for up to 8 s in the worst case (see [kafka-producer.md](kafka-producer.md)), so this can limit throughput when Kafka is slow. |
| `server.tomcat.max-connections` | `8192` | Connections held open at once. Once reached, new ones wait in the `accept-count` backlog. |
| `server.tomcat.connection-timeout` | `20s` (Tomcat default) | How long Tomcat waits for the request line after accepting a connection. |
