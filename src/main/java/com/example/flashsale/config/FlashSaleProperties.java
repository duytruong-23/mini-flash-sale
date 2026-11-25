package com.example.flashsale.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties("flashsale")
public record FlashSaleProperties(@DefaultValue RateLimit rateLimit) {

    /**
     * Fixed-window rate limit per user.
     *
     * @param maxRequests requests allowed per window
     * @param window      window length; also the TTL of the counter key
     */
    public record RateLimit(@DefaultValue("5") int maxRequests,
                            @DefaultValue("60s") Duration window) {
    }
}
