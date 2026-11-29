package com.example.flashsale.api.dto;

/**
 * @param remaining  stock left in Redis
 * @param buyers     users holding a reservation (SCARD of the buyers set)
 * @param ordersInDb orders persisted in Postgres; catches up with {@code buyers} once consumers are done
 */
public record SaleStatsResponse(String productId, long remaining, long buyers, long ordersInDb) {
}
