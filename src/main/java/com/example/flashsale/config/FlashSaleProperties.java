package com.example.flashsale.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties("flashsale")
public record FlashSaleProperties(@DefaultValue RateLimit rateLimit,
                                  @DefaultValue Kafka kafka) {

    /**
     * Fixed-window rate limit per user.
     *
     * @param maxRequests requests allowed per window
     * @param window      window length; also the TTL of the counter key
     */
    public record RateLimit(@DefaultValue("5") int maxRequests,
                            @DefaultValue("60s") Duration window) {
    }

    /**
     * @param ordersTopic topic for {@code OrderCreatedEvent}, keyed by userId
     * @param dltTopic    dead-letter topic of the notification consumer (used from Phase 4)
     * @param partitions  partitions of both topics
     * @param sendTimeout how long a request waits for the broker to confirm the event
     * @param dedupTtl    TTL of the {@code processed:order:{orderId}} dedup key
     */
    public record Kafka(@DefaultValue("orders.created") String ordersTopic,
                        @DefaultValue("orders.created.DLT") String dltTopic,
                        @DefaultValue("3") int partitions,
                        @DefaultValue("5s") Duration sendTimeout,
                        @DefaultValue("24h") Duration dedupTtl) {
    }
}
