package com.example.flashsale.api;

import com.example.flashsale.api.dto.CreateSaleRequest;
import com.example.flashsale.api.dto.SaleStatsResponse;
import com.example.flashsale.api.dto.StockResponse;
import com.example.flashsale.service.OrderService;
import com.example.flashsale.service.StockService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
    private final OrderService orderService;

    /** Sets the stock and clears the buyers of a product. */
    @PostMapping("/sales")
    @ResponseStatus(HttpStatus.CREATED)
    public StockResponse createSale(@Valid @RequestBody CreateSaleRequest request) {
        stockService.initSale(request.productId(), request.stock());
        return new StockResponse(request.productId(), request.stock());
    }

    /** 404 SALE_NOT_FOUND if the sale was never initialised. */
    @GetMapping("/stats/{productId}")
    public SaleStatsResponse stats(@PathVariable String productId) {
        return new SaleStatsResponse(productId,
                stockService.remaining(productId),
                stockService.buyerCount(productId),
                orderService.countOrders(productId));
    }
}
