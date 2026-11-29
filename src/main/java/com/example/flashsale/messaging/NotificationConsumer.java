package com.example.flashsale.messaging;

import com.example.flashsale.config.KafkaConfig;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Pretends to email the buyer. Its own consumer group, so it reads every order event independently
 * of {@link OrderPersistenceConsumer}: a slow or failing notification never holds back persistence.
 * Failures are retried, then sent to the DLT (see {@link KafkaConfig#NOTIFICATION_CONTAINER_FACTORY}).
 */
@Slf4j
@Component
public class NotificationConsumer {

    public static final String GROUP_ID = "notification-service";

    /** Users whose id starts with this always fail, to demonstrate retry + DLT. */
    static final String FAILING_USER_PREFIX = "fail-";

    @KafkaListener(topics = "${flashsale.kafka.orders-topic}", groupId = GROUP_ID,
            containerFactory = KafkaConfig.NOTIFICATION_CONTAINER_FACTORY)
    public void onOrderCreated(OrderCreatedEvent event) {
        log.info("Sending email to {} for order {}", event.userId(), event.orderId());
        if (event.userId().startsWith(FAILING_USER_PREFIX)) {
            throw new IllegalStateException("Simulated email failure for user " + event.userId());
        }
    }
}
