package com.example.flashsale.service;

import com.example.flashsale.messaging.EventPublishException;
import com.example.flashsale.messaging.OrderCreatedEvent;
import com.example.flashsale.messaging.OrderEventProducer;
import com.example.flashsale.persistence.OrderEntity;
import com.example.flashsale.persistence.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private final RateLimiter rateLimiter;
    private final StockService stockService;
    private final OrderEventProducer producer;
    private final OrderRepository orderRepository;
    private final Clock clock;

    /**
     * Rate-limits the user, reserves one unit of stock, then publishes {@link OrderCreatedEvent}.
     * The order row is written later by {@code OrderPersistenceConsumer}.
     *
     * @return the id of the accepted order
     * @throws FlashSaleException ORDER_NOT_PUBLISHED (503) if Kafka did not confirm the event;
     *                            the reservation is undone first
     */
    public UUID placeOrder(String userId, String productId) {
        rateLimiter.check(userId);
        stockService.reserve(productId, userId);

        OrderCreatedEvent event = new OrderCreatedEvent(UUID.randomUUID(), userId, productId, clock.instant());
        try {
            producer.publish(event);
        } catch (EventPublishException e) {
            log.warn("Publish failed, releasing stock: order={} user={} product={}",
                    event.orderId(), userId, productId, e);
            stockService.release(productId, userId);
            throw new FlashSaleException(ErrorCode.ORDER_NOT_PUBLISHED,
                    "Order could not be placed, please retry");
        }
        log.info("Order accepted: order={} user={} product={}", event.orderId(), userId, productId);
        return event.orderId();
    }

    public List<OrderEntity> ordersOf(String userId) {
        return orderRepository.findByUserIdOrderByCreatedAtDesc(userId);
    }

    public long countOrders(String productId) {
        return orderRepository.countByProductId(productId);
    }
}
