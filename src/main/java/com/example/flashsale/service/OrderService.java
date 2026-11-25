package com.example.flashsale.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final RateLimiter rateLimiter;
    private final StockService stockService;

    /**
     * Rate-limits the user, then reserves one unit of stock.
     * Phase 2: the order is only reserved in Redis; publishing to Kafka comes in Phase 3.
     *
     * @return the id of the accepted order
     */
    public UUID placeOrder(String userId, String productId) {
        rateLimiter.check(userId);
        stockService.reserve(productId, userId);
        UUID orderId = UUID.randomUUID();
        log.info("Order accepted: order={} user={} product={}", orderId, userId, productId);
        return orderId;
    }
}
