package com.example.flashsale.service;

import com.example.flashsale.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** StockService against real Redis: the compensation path (release). */
class StockServiceTest extends AbstractIntegrationTest {

    @Autowired
    StockService stockService;

    final String productId = "p-" + UUID.randomUUID();

    @Test
    void releaseGivesUnitBackAndLetsUserBuyAgain() {
        stockService.initSale(productId, 1);
        stockService.reserve(productId, "alice");
        assertThat(stockService.remaining(productId)).isZero();

        stockService.release(productId, "alice");

        assertThat(stockService.remaining(productId)).isEqualTo(1);
        assertThat(stockService.buyerCount(productId)).isZero();
        assertThat(stockService.reserve(productId, "alice")).isZero(); // may buy again
    }

    @Test
    void releaseTwiceGivesBackOnlyOnce() {
        stockService.initSale(productId, 2);
        stockService.reserve(productId, "alice");

        stockService.release(productId, "alice");
        stockService.release(productId, "alice");

        assertThat(stockService.remaining(productId)).isEqualTo(2);
    }

    @Test
    void releaseOfNonBuyerChangesNothing() {
        stockService.initSale(productId, 3);

        stockService.release(productId, "bob");

        assertThat(stockService.remaining(productId)).isEqualTo(3);
    }
}
