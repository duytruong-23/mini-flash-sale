package com.example.flashsale.messaging;

import com.example.flashsale.AbstractIntegrationTest;
import com.example.flashsale.config.FlashSaleProperties;
import com.example.flashsale.persistence.OrderRepository;
import com.example.flashsale.service.StockService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Kafka → OrderPersistenceConsumer → Postgres, against real containers. */
class OrderPersistenceIntegrationTest extends AbstractIntegrationTest {

    static final Duration PERSIST_TIMEOUT = Duration.ofSeconds(10);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JsonMapper json;

    @Autowired
    StockService stockService;

    @Autowired
    OrderRepository orderRepository;

    @Autowired
    KafkaTemplate<String, Object> kafkaTemplate;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    FlashSaleProperties properties;

    final String productId = "p-" + UUID.randomUUID();

    @Test
    void placedOrderIsPersistedWithinTenSeconds() throws Exception {
        stockService.initSale(productId, 5);
        String userId = "u-" + UUID.randomUUID();

        String body = mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new PlaceOrder(userId, productId))))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        UUID orderId = UUID.fromString(json.readTree(body).get("orderId").asString());

        await().atMost(PERSIST_TIMEOUT).until(() -> orderRepository.countByOrderId(orderId) == 1);

        mockMvc.perform(get("/orders").param("userId", userId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].orderId").value(orderId.toString()))
                .andExpect(jsonPath("$[0].productId").value(productId))
                .andExpect(jsonPath("$[0].status").value("CREATED"));

        mockMvc.perform(get("/admin/stats/" + productId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remaining").value(4))
                .andExpect(jsonPath("$.buyers").value(1))
                .andExpect(jsonPath("$.ordersInDb").value(1));
    }

    @Test
    void sameEventTwiceGivesOneRow() throws Exception {
        String userId = "u-" + UUID.randomUUID();
        OrderCreatedEvent event = event(userId);

        send(userId, event);
        send(userId, event);
        awaitProcessedAfter(userId); // both copies have been consumed by now

        assertThat(orderRepository.countByOrderId(event.orderId())).isEqualTo(1);
    }

    @Test
    void dbConstraintCatchesDuplicateWhenRedisKeyIsGone() throws Exception {
        String userId = "u-" + UUID.randomUUID();
        OrderCreatedEvent event = event(userId);

        send(userId, event);
        await().atMost(PERSIST_TIMEOUT).until(() -> orderRepository.countByOrderId(event.orderId()) == 1);

        // Simulate an expired / evicted dedup key: only the unique constraint can stop the duplicate now.
        redis.delete("processed:order:" + event.orderId());
        send(userId, event);
        awaitProcessedAfter(userId);

        assertThat(orderRepository.countByOrderId(event.orderId())).isEqualTo(1);
    }

    @Test
    void statsOfUnknownSaleIsNotFound() throws Exception {
        mockMvc.perform(get("/admin/stats/" + productId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SALE_NOT_FOUND"));
    }

    // --- helpers -------------------------------------------------------------------------------

    private OrderCreatedEvent event(String userId) {
        return new OrderCreatedEvent(UUID.randomUUID(), userId, productId, Instant.now().truncatedTo(ChronoUnit.MICROS));
    }

    private void send(String key, OrderCreatedEvent event) throws Exception {
        kafkaTemplate.send(properties.kafka().ordersTopic(), key, event).get();
    }

    /**
     * Sends a marker event with the same key, hence to the same partition, and waits until it is
     * persisted. A partition is consumed in order, so every earlier event with that key is done.
     */
    private void awaitProcessedAfter(String key) throws Exception {
        OrderCreatedEvent marker = event("marker-" + UUID.randomUUID());
        send(key, marker);
        await().atMost(PERSIST_TIMEOUT).until(() -> orderRepository.countByOrderId(marker.orderId()) == 1);
    }

    record PlaceOrder(String userId, String productId) {
    }
}
