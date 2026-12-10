package com.example.webhook.rate_limit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * Distributed fixed-window rate limiter backed by an atomic Redis Lua script
 * (INCR + PEXPIRE) so multiple application instances share rate-limit state.
 */
@Component
public class RedisRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);

    private static final DefaultRedisScript<Long> INCREMENT_SCRIPT = new DefaultRedisScript<>(
            """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('PEXPIRE', KEYS[1], ARGV[1])
            end
            return current
            """,
            Long.class
    );

    private final StringRedisTemplate redisTemplate;

    public RedisRateLimiter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public boolean allow(String key, int limit, Duration window) {
        if (limit <= 0) {
            return true;
        }
        try {
            Long count = redisTemplate.execute(
                    INCREMENT_SCRIPT,
                    List.of(key),
                    String.valueOf(Math.max(1L, window.toMillis()))
            );
            return count == null || count <= limit;
        } catch (Exception ex) {
            // Fail open if Redis is unavailable so database-backed ingestion is not blocked.
            log.warn("Rate limiter Redis check failed for key={}: {}", key, ex.getMessage());
            return true;
        }
    }
}
