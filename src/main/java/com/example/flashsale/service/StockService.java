package com.example.flashsale.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import java.util.List;

/** Stock and buyers of a sale, kept in Redis (the source of truth for stock). */
@Slf4j
@Service
@RequiredArgsConstructor
public class StockService {

    private final StringRedisTemplate redis;
    private final RedisScript<Long> reserveStockScript;
    private final RedisScript<Long> releaseStockScript;

    /** Starts (or restarts) a sale: sets the stock and forgets previous buyers. */
    public void initSale(String productId, int stock) {
        // Two separate commands: an admin reset is not expected to race with live traffic.
        redis.delete(buyersKey(productId));
        redis.opsForValue().set(stockKey(productId), Integer.toString(stock));
        log.info("Sale initialised: product={} stock={}", productId, stock);
    }

    /**
     * Atomically takes one unit of stock for the user.
     *
     * @return the remaining stock after this reservation
     * @throws FlashSaleException SALE_NOT_FOUND, ALREADY_PURCHASED or SOLD_OUT
     */
    public long reserve(String productId, String userId) {
        Long result = redis.execute(reserveStockScript,
                List.of(stockKey(productId), buyersKey(productId)), userId);
        long code = result == null ? -3 : result;
        if (code == -3) {
            throw new FlashSaleException(ErrorCode.SALE_NOT_FOUND, "No sale for product " + productId);
        }
        if (code == -2) {
            throw new FlashSaleException(ErrorCode.ALREADY_PURCHASED,
                    "User " + userId + " already bought product " + productId);
        }
        if (code == -1) {
            throw new FlashSaleException(ErrorCode.SOLD_OUT, "Product " + productId + " is sold out");
        }
        log.info("Stock reserved: product={} user={} remaining={}", productId, userId, code);
        return code;
    }

    /**
     * Gives the user's unit back (compensation when the order could not be published).
     * Does nothing if the user is not a buyer, so calling it twice is safe.
     */
    public void release(String productId, String userId) {
        Long released = redis.execute(releaseStockScript,
                List.of(stockKey(productId), buyersKey(productId)), userId);
        log.info("Stock released: product={} user={} released={}", productId, userId,
                Long.valueOf(1).equals(released));
    }

    /** Number of users who reserved a unit of this product (SCARD of the buyers set). */
    public long buyerCount(String productId) {
        Long size = redis.opsForSet().size(buyersKey(productId));
        return size == null ? 0 : size;
    }

    /** @throws FlashSaleException SALE_NOT_FOUND if the sale was never initialised */
    public long remaining(String productId) {
        String value = redis.opsForValue().get(stockKey(productId));
        if (value == null) {
            throw new FlashSaleException(ErrorCode.SALE_NOT_FOUND, "No sale for product " + productId);
        }
        return Long.parseLong(value);
    }

    static String stockKey(String productId) {
        return "sale:" + productId + ":stock";
    }

    static String buyersKey(String productId) {
        return "sale:" + productId + ":buyers";
    }
}
