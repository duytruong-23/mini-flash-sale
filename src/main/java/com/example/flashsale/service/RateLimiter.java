package com.example.flashsale.service;

import com.example.flashsale.config.FlashSaleProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Fixed-window rate limit per user: key {@code rl:{userId}:{windowIndex}} is INCRemented on every
 * request and expires after one window. With the default 60s window the index is the epoch minute.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimiter {

    private final StringRedisTemplate redis;
    private final FlashSaleProperties properties;
    private final Clock clock;

    /** Counts this request; @throws FlashSaleException RATE_LIMITED once the user is over the limit. */
    public void check(String userId) {
        FlashSaleProperties.RateLimit limit = properties.rateLimit();
        long windowIndex = clock.instant().getEpochSecond() / limit.window().toSeconds();
        String key = "rl:" + userId + ":" + windowIndex;

        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1) {
            // Not atomic with INCR (GAPS G9); worst case is a key left without TTL.
            redis.expire(key, limit.window());
        }
        if (count != null && count > limit.maxRequests()) {
            log.info("Rate limited: user={} count={}", userId, count);
            throw new FlashSaleException(ErrorCode.RATE_LIMITED,
                    "More than " + limit.maxRequests() + " requests in " + limit.window().toSeconds() + "s");
        }
    }
}
