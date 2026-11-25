package com.example.flashsale.api;

import com.example.flashsale.api.dto.StockResponse;
import com.example.flashsale.service.StockService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class StockController {

    private final StockService stockService;

    @GetMapping("/products/{productId}/stock")
    public StockResponse stock(@PathVariable String productId) {
        return new StockResponse(productId, stockService.remaining(productId));
    }
}
