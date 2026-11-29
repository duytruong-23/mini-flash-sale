package com.example.flashsale.messaging;

import com.example.flashsale.config.FlashSaleProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventProducer {

    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final FlashSaleProperties properties;

    /**
     * Sends the event and blocks until the broker confirms it (acks=all).
     *
     * @throws EventPublishException if it is not confirmed within {@code flashsale.kafka.send-timeout},
     *                               or {@code send()} itself fails (e.g. no metadata within
     *                               {@code max.block.ms} because the broker is down).
     *                               A timeout does not prove the event was not written (GAPS G2).
     */
    public void publish(OrderCreatedEvent event) {
        String topic = properties.kafka().ordersTopic();
        Duration timeout = properties.kafka().sendTimeout();
        try {
            SendResult<String, Object> result = kafkaTemplate.send(topic, event.userId(), event)
                    .get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            log.info("Event published: order={} partition={} offset={}", event.orderId(),
                    result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new EventPublishException("Interrupted while publishing order " + event.orderId(), e);
        } catch (ExecutionException | TimeoutException | RuntimeException e) {
            // RuntimeException: send() throws KafkaException synchronously when it cannot even
            // queue the record, instead of returning a failed future.
            throw new EventPublishException("Could not publish order " + event.orderId(), e);
        }
    }
}
