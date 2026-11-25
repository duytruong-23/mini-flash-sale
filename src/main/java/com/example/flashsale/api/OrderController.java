package com.example.flashsale.api;

import com.example.flashsale.api.dto.OrderAcceptedResponse;
import com.example.flashsale.api.dto.PlaceOrderRequest;
import com.example.flashsale.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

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
}
