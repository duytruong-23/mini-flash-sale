package com.example.flashsale.messaging;

import java.time.Instant;
import java.util.UUID;

/** Published to {@code orders.created} once stock is reserved; key = userId. */
public record OrderCreatedEvent(UUID orderId, String userId, String productId, Instant createdAt) {
}
