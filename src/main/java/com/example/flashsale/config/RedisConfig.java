package com.example.flashsale.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.script.RedisScript;

@Configuration(proxyBeanMethods = false)
public class RedisConfig {

    /** Check stock + check buyer + DECR + SADD in one atomic step (see reserve_stock.lua). */
    @Bean
    RedisScript<Long> reserveStockScript() {
        return RedisScript.of(new ClassPathResource("scripts/reserve_stock.lua"), Long.class);
    }

    /** SREM buyer + INCR stock, only if the user was a buyer (see release_stock.lua). */
    @Bean
    RedisScript<Long> releaseStockScript() {
        return RedisScript.of(new ClassPathResource("scripts/release_stock.lua"), Long.class);
    }
}
