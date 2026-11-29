package com.example.flashsale.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Topics and listener factories. Producer and consumer factories are Spring Boot's, configured
 * in application.yml ({@code spring.kafka.*}: acks=all, idempotence, Jackson 3 JSON).
 * Each consumer that needs different error handling gets its own factory (GAPS G5).
 * The DLT logger uses Boot's default {@code kafkaListenerContainerFactory}.
 */
@Configuration(proxyBeanMethods = false)
public class KafkaConfig {

    public static final String ORDER_CONTAINER_FACTORY = "orderContainerFactory";
    public static final String NOTIFICATION_CONTAINER_FACTORY = "notificationContainerFactory";

    @Bean
    NewTopic ordersTopic(FlashSaleProperties properties) {
        FlashSaleProperties.Kafka kafka = properties.kafka();
        return TopicBuilder.name(kafka.ordersTopic()).partitions(kafka.partitions()).replicas(1).build();
    }

    /** Same partition count as the source topic: the recoverer keeps the partition number (GAPS G10). */
    @Bean
    NewTopic ordersDltTopic(FlashSaleProperties properties) {
        FlashSaleProperties.Kafka kafka = properties.kafka();
        return TopicBuilder.name(kafka.dltTopic()).partitions(kafka.partitions()).replicas(1).build();
    }

    /**
     * For {@code OrderPersistenceConsumer}: the offset is committed only when the listener calls
     * {@code Acknowledgment.acknowledge()}, i.e. after the order is in the database.
     */
    @Bean(ORDER_CONTAINER_FACTORY)
    ConcurrentKafkaListenerContainerFactory<String, Object> orderContainerFactory(
            ConsumerFactory<String, Object> consumerFactory) {
        ConcurrentKafkaListenerContainerFactory<String, Object> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL);
        return factory;
    }

    /**
     * For {@code NotificationConsumer}: a failed record is retried {@code notification-retries} times,
     * {@code notification-backoff} apart, then published to the DLT (same partition) and skipped.
     * The error handler is built here, not declared as a bean, so Boot does not also attach it to
     * its default factory.
     */
    @Bean(NOTIFICATION_CONTAINER_FACTORY)
    ConcurrentKafkaListenerContainerFactory<String, Object> notificationContainerFactory(
            ConsumerFactory<String, Object> consumerFactory,
            KafkaTemplate<String, Object> kafkaTemplate,
            FlashSaleProperties properties) {
        FlashSaleProperties.Kafka kafka = properties.kafka();
        DeadLetterPublishingRecoverer toDlt = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, ex) -> new TopicPartition(kafka.dltTopic(), record.partition()));
        FixedBackOff backOff = new FixedBackOff(kafka.notificationBackoff().toMillis(), kafka.notificationRetries());

        ConcurrentKafkaListenerContainerFactory<String, Object> factory = new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(new DefaultErrorHandler(toDlt, backOff));
        return factory;
    }
}
