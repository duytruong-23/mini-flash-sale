package com.example.flashsale.service;

import com.example.flashsale.AbstractIntegrationTest;
import com.example.flashsale.config.FlashSaleProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** RateLimiter against real Redis, with a pinned clock so the window boundary is deterministic. */
class RateLimiterTest extends AbstractIntegrationTest {

    // 12:00:00 UTC — start of a window, epoch minute 29_000_000
    static final Instant WINDOW_START = Instant.ofEpochSecond(29_000_000L * 60);

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    FlashSaleProperties properties;

    final String userId = "u-" + UUID.randomUUID();

    @Test
    void allowsFiveRequestsPerMinuteThenRejects() {
        RateLimiter limiter = limiterAt(WINDOW_START.plusSeconds(10));

        for (int i = 0; i < 5; i++) {
            limiter.check(userId);
        }
        assertThatThrownBy(() -> limiter.check(userId))
                .isInstanceOf(FlashSaleException.class)
                .extracting(e -> ((FlashSaleException) e).code())
                .isEqualTo(ErrorCode.RATE_LIMITED);
    }

    @Test
    void counterExpiresAfterOneWindow() {
        limiterAt(WINDOW_START).check(userId);

        Long ttl = redis.getExpire("rl:" + userId + ":29000000");
        assertThat(ttl).isBetween(1L, 60L);
    }

    @Test
    void nextWindowStartsFresh() {
        RateLimiter thisMinute = limiterAt(WINDOW_START.plusSeconds(59));
        for (int i = 0; i < 5; i++) {
            thisMinute.check(userId);
        }

        RateLimiter nextMinute = limiterAt(WINDOW_START.plusSeconds(60));
        nextMinute.check(userId); // does not throw
    }

    @Test
    void usersAreLimitedIndependently() {
        RateLimiter limiter = limiterAt(WINDOW_START);
        for (int i = 0; i < 5; i++) {
            limiter.check(userId);
        }
        limiter.check("other-" + userId); // does not throw
    }

    private RateLimiter limiterAt(Instant now) {
        return new RateLimiter(redis, properties, Clock.fixed(now, ZoneOffset.UTC));
    }
}
