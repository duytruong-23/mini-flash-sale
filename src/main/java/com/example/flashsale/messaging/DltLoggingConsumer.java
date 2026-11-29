package com.example.flashsale.messaging;

import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** Makes dead letters visible in the log. Uses Boot's default listener factory. */
@Slf4j
@Component
public class DltLoggingConsumer {

    public static final String GROUP_ID = "dlt-logger";

    @KafkaListener(topics = "${flashsale.kafka.dlt-topic}", groupId = GROUP_ID)
    public void onDeadLetter(ConsumerRecord<String, OrderCreatedEvent> record) {
        OrderCreatedEvent event = record.value();
        log.warn("Dead letter: order={} user={} partition={} offset={} originalTopic={} error={}",
                event.orderId(), event.userId(), record.partition(), record.offset(),
                header(record, KafkaHeaders.DLT_ORIGINAL_TOPIC),
                header(record, KafkaHeaders.DLT_EXCEPTION_MESSAGE));
    }

    private static String header(ConsumerRecord<?, ?> record, String name) {
        Header header = record.headers().lastHeader(name);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }
}
