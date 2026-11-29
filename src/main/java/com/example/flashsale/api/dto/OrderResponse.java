package com.example.flashsale.api.dto;

import com.example.flashsale.persistence.OrderEntity;

import java.time.Instant;
import java.util.UUID;

public record OrderResponse(UUID orderId, String userId, String productId, String status, Instant createdAt) {

    public static OrderResponse from(OrderEntity order) {
        return new OrderResponse(order.getOrderId(), order.getUserId(), order.getProductId(),
                order.getStatus(), order.getCreatedAt());
    }
}
