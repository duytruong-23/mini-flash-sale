package com.example.flashsale.messaging;

import com.example.flashsale.config.FlashSaleProperties;
import com.example.flashsale.config.KafkaConfig;
import com.example.flashsale.persistence.OrderEntity;
import com.example.flashsale.persistence.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Writes each {@link OrderCreatedEvent} to Postgres exactly once, with two layers of idempotency:
 * Redis {@code SET NX} as a fast path, and the unique constraints of {@code orders} as the source of
 * truth. The offset is acknowledged only after the event is handled.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderPersistenceConsumer {

    public static final String GROUP_ID = "order-service";

    private final OrderRepository orderRepository;
    private final StringRedisTemplate redis;
    private final FlashSaleProperties properties;

    @KafkaListener(topics = "${flashsale.kafka.orders-topic}", groupId = GROUP_ID,
            containerFactory = KafkaConfig.ORDER_CONTAINER_FACTORY)
    public void onOrderCreated(OrderCreatedEvent event, Acknowledgment ack) {
        log.info("Order event consumed: order={} user={} product={}",
                event.orderId(), event.userId(), event.productId());

        // Set before the insert, as planned; if the insert fails the order is skipped on redelivery (GAPS G1).
        Boolean firstTime = redis.opsForValue().setIfAbsent(
                "processed:order:" + event.orderId(), "1", properties.kafka().dedupTtl());
        if (!Boolean.TRUE.equals(firstTime)) {
            log.info("Duplicate order event skipped (Redis): order={}", event.orderId());
            ack.acknowledge();
            return;
        }

        try {
            orderRepository.save(new OrderEntity(event.orderId(), event.userId(), event.productId(), event.createdAt()));
            log.info("Order persisted: order={}", event.orderId());
        } catch (DataIntegrityViolationException e) {
            log.info("Duplicate order event skipped (DB constraint): order={}", event.orderId());
        }
        ack.acknowledge();
    }
}
