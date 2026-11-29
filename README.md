# Mini Flash Sale

A minimal flash-sale backend: one product, limited stock, many concurrent buyers.
Spring Boot 4 + Redis (stock, rate limit) + Kafka (asynchronous orders) + Postgres.

> Work in progress — this README is completed in Phase 5 (how to run, architecture, load-test results, trade-offs).
> Plan and progress: [documents/PLAN.md](documents/PLAN.md), [documents/PROGRESS.md](documents/PROGRESS.md).

## Why a failing notification does not affect order persistence

Every `OrderCreatedEvent` on `orders.created` is read by two consumers in **different consumer groups**:

| Consumer                   | Group                  | Job                     | On failure                                   |
| -------------------------- | ---------------------- | ----------------------- | -------------------------------------------- |
| `OrderPersistenceConsumer` | `order-service`        | insert the order row    | offset not acknowledged → record redelivered |
| `NotificationConsumer`     | `notification-service` | "send" the email (log)  | 3 retries, 1 s apart → `orders.created.DLT`  |

Kafka delivers each record to **every group** and stores a **separate committed offset per group**. So:

- When a notification fails, only the `notification-service` consumer stops on that record. It retries
  3 times (blocking only its own partition for ~3 s), then publishes the record to `orders.created.DLT`
  and moves on. `DltLoggingConsumer` logs each dead letter at WARN.
- The `order-service` consumer never sees that failure. It has already read the same record, written the
  order to Postgres and acknowledged its own offset.
- Each consumer has its own listener container factory (manual ack for orders, retry + DLT for
  notifications), so their error handling can't interfere either.

Try it: an order from a user whose id starts with `fail-` always fails its notification.
`NotificationDltIntegrationTest` checks that such an order is in the database **and** in the DLT.

The two consumers do share one application here (PLAN §1). If the JVM goes down, both stop, and each
resumes from its own committed offset when it comes back.
