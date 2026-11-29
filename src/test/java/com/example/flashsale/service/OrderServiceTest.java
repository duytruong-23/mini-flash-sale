package com.example.flashsale.service;

import com.example.flashsale.messaging.EventPublishException;
import com.example.flashsale.messaging.OrderCreatedEvent;
import com.example.flashsale.messaging.OrderEventProducer;
import com.example.flashsale.persistence.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Order flow decisions without infrastructure: publish failure must undo the reservation. */
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");

    @Mock RateLimiter rateLimiter;
    @Mock StockService stockService;
    @Mock OrderEventProducer producer;
    @Mock OrderRepository orderRepository;

    OrderService orderService;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(rateLimiter, stockService, producer, orderRepository,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void publishesEventAfterReserving() {
        UUID orderId = orderService.placeOrder("alice", "p1");

        ArgumentCaptor<OrderCreatedEvent> event = ArgumentCaptor.forClass(OrderCreatedEvent.class);
        var order = inOrder(rateLimiter, stockService, producer);
        order.verify(rateLimiter).check("alice");
        order.verify(stockService).reserve("p1", "alice");
        order.verify(producer).publish(event.capture());

        assertThat(event.getValue()).isEqualTo(new OrderCreatedEvent(orderId, "alice", "p1", NOW));
        verify(stockService, never()).release(any(), any());
    }

    @Test
    void publishFailureReleasesStockAndReturns503() {
        doThrow(new EventPublishException("broker down", new RuntimeException()))
                .when(producer).publish(any());

        assertThatThrownBy(() -> orderService.placeOrder("alice", "p1"))
                .isInstanceOf(FlashSaleException.class)
                .extracting(e -> ((FlashSaleException) e).code())
                .isEqualTo(ErrorCode.ORDER_NOT_PUBLISHED);
        assertThat(ErrorCode.ORDER_NOT_PUBLISHED.status().value()).isEqualTo(503);

        verify(stockService).release("p1", "alice");
    }

    @Test
    void rejectedReservationPublishesNothing() {
        doThrow(new FlashSaleException(ErrorCode.SOLD_OUT, "sold out"))
                .when(stockService).reserve("p1", "alice");

        assertThatThrownBy(() -> orderService.placeOrder("alice", "p1"))
                .isInstanceOf(FlashSaleException.class);

        verify(producer, never()).publish(any());
        verify(stockService, never()).release(any(), any());
    }
}
