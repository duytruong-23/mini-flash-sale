package com.example.flashsale.api;

import com.example.flashsale.api.dto.OrderAcceptedResponse;
import com.example.flashsale.api.dto.OrderResponse;
import com.example.flashsale.api.dto.PlaceOrderRequest;
import com.example.flashsale.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public OrderAcceptedResponse placeOrder(@Valid @RequestBody PlaceOrderRequest request) {
        return new OrderAcceptedResponse(orderService.placeOrder(request.userId(), request.productId()));
    }

    /** Persisted orders of a user, newest first. Accepted orders appear once the consumer has written them. */
    @GetMapping
    public List<OrderResponse> ordersOf(@RequestParam String userId) {
        return orderService.ordersOf(userId).stream().map(OrderResponse::from).toList();
    }
}
