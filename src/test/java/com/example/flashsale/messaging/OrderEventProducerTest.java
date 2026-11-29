package com.example.flashsale.messaging;

import com.example.flashsale.config.FlashSaleProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** Every way a send can fail must surface as EventPublishException, so OrderService compensates. */
@ExtendWith(MockitoExtension.class)
class OrderEventProducerTest {

    @Mock
    KafkaTemplate<String, Object> kafkaTemplate;

    final FlashSaleProperties properties = new FlashSaleProperties(
            new FlashSaleProperties.RateLimit(5, Duration.ofSeconds(60)),
            new FlashSaleProperties.Kafka("orders.created", "orders.created.DLT", 3,
                    Duration.ofMillis(200), Duration.ofHours(24), 3, Duration.ofSeconds(1)));

    final OrderCreatedEvent event = new OrderCreatedEvent(UUID.randomUUID(), "alice", "p1", Instant.now());

    @Test
    void sendThrowingSynchronouslyIsWrapped() {
        // What KafkaTemplate does when the broker is down: no metadata within max.block.ms.
        when(kafkaTemplate.send(anyString(), anyString(), any()))
                .thenThrow(new KafkaException("Send failed"));

        assertThatThrownBy(() -> producer().publish(event)).isInstanceOf(EventPublishException.class);
    }

    @Test
    void failedFutureIsWrapped() {
        when(kafkaTemplate.send(anyString(), anyString(), any()))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("not enough replicas")));

        assertThatThrownBy(() -> producer().publish(event)).isInstanceOf(EventPublishException.class);
    }

    @Test
    void unconfirmedSendTimesOut() {
        when(kafkaTemplate.send(anyString(), anyString(), any()))
                .thenReturn(new CompletableFuture<SendResult<String, Object>>()); // never completes

        assertThatThrownBy(() -> producer().publish(event)).isInstanceOf(EventPublishException.class);
    }

    private OrderEventProducer producer() {
        return new OrderEventProducer(kafkaTemplate, properties);
    }
}
