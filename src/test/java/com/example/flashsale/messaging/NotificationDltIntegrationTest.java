package com.example.flashsale.messaging;

import com.example.flashsale.AbstractIntegrationTest;
import com.example.flashsale.config.FlashSaleProperties;
import com.example.flashsale.persistence.OrderRepository;
import com.example.flashsale.service.OrderService;
import com.example.flashsale.service.StockService;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.support.KafkaHeaders;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * A failing notification ends up in the DLT after its retries, while the order itself is still
 * persisted: the two consumers are in different groups and track their offsets separately.
 */
class NotificationDltIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    OrderService orderService;

    @Autowired
    StockService stockService;

    @Autowired
    OrderRepository orderRepository;

    @Autowired
    ConsumerFactory<String, Object> consumerFactory;

    @Autowired
    FlashSaleProperties properties;

    @Test
    void failingNotificationGoesToDltButOrderIsSaved() {
        String productId = "p-" + UUID.randomUUID();
        String userId = "fail-xyz-" + UUID.randomUUID();
        stockService.initSale(productId, 1);

        UUID orderId = orderService.placeOrder(userId, productId);

        // Order consumer is unaffected by the notification failure.
        await().atMost(Duration.ofSeconds(10)).until(() -> orderRepository.countByOrderId(orderId) == 1);

        // Notification: 1 attempt + 3 retries, 1s apart (~3s), then published to the DLT.
        ConsumerRecord<String, Object> deadLetter = awaitDeadLetter(orderId, Duration.ofSeconds(20));

        assertThat(deadLetter.key()).isEqualTo(userId);
        assertThat(((OrderCreatedEvent) deadLetter.value()).userId()).isEqualTo(userId);
        assertThat(header(deadLetter, KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo(properties.kafka().ordersTopic());
        assertThat(header(deadLetter, KafkaHeaders.DLT_EXCEPTION_MESSAGE)).contains("Simulated email failure");
    }

    /** Reads the DLT from the beginning with a throwaway consumer group until the order shows up. */
    private ConsumerRecord<String, Object> awaitDeadLetter(UUID orderId, Duration timeout) {
        AtomicReference<ConsumerRecord<String, Object>> found = new AtomicReference<>();
        try (Consumer<String, Object> consumer =
                     consumerFactory.createConsumer("test-dlt-" + UUID.randomUUID(), "test-dlt-reader")) {
            consumer.subscribe(List.of(properties.kafka().dltTopic()));
            await().atMost(timeout).until(() -> {
                for (ConsumerRecord<String, Object> record : consumer.poll(Duration.ofMillis(500))) {
                    if (record.value() instanceof OrderCreatedEvent event && event.orderId().equals(orderId)) {
                        found.set(record);
                    }
                }
                return found.get() != null;
            });
        }
        return found.get();
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
