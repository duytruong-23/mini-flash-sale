package com.example.flashsale.api;

import com.example.flashsale.api.dto.CreateSaleRequest;
import com.example.flashsale.api.dto.StockResponse;
import com.example.flashsale.service.StockService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final StockService stockService;

    /** Sets the stock and clears the buyers of a product. */
    @PostMapping("/sales")
    @ResponseStatus(HttpStatus.CREATED)
    public StockResponse createSale(@Valid @RequestBody CreateSaleRequest request) {
        stockService.initSale(request.productId(), request.stock());
        return new StockResponse(request.productId(), request.stock());
    }
}
