package com.example.flashsale.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;

/**
 * Topics and listener factories. Producer and consumer factories are Spring Boot's, configured
 * in application.yml ({@code spring.kafka.*}: acks=all, idempotence, Jackson 3 JSON).
 */
@Configuration(proxyBeanMethods = false)
public class KafkaConfig {

    public static final String ORDER_CONTAINER_FACTORY = "orderContainerFactory";

    @Bean
    NewTopic ordersTopic(FlashSaleProperties properties) {
        FlashSaleProperties.Kafka kafka = properties.kafka();
        return TopicBuilder.name(kafka.ordersTopic()).partitions(kafka.partitions()).replicas(1).build();
    }

    /** Same partition count as the source topic (GAPS G10). Consumed from Phase 4. */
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
}
