package com.example.flashsale.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<OrderEntity, Long> {

    List<OrderEntity> findByUserIdOrderByCreatedAtDesc(String userId);

    long countByProductId(String productId);

    long countByOrderId(UUID orderId);
}
