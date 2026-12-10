package com.example.webhook.rate_limit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RedisRateLimiterTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    private RedisRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        rateLimiter = new RedisRateLimiter(redisTemplate);
    }

    @Test
    void allowsUpToLimitAndRejectsBeyondLimit() {
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of("rl:test")), eq("1000")))
                .thenReturn(1L, 2L, 3L);

        assertTrue(rateLimiter.allow("rl:test", 2, Duration.ofSeconds(1)));
        assertTrue(rateLimiter.allow("rl:test", 2, Duration.ofSeconds(1)));
        assertFalse(rateLimiter.allow("rl:test", 2, Duration.ofSeconds(1)));
    }

    @Test
    void failsOpenWhenRedisIsUnavailable() {
        when(redisTemplate.execute(any(RedisScript.class), eq(List.of("rl:test")), eq("1000")))
                .thenThrow(new RedisConnectionFailureException("Redis down"));

        assertTrue(rateLimiter.allow("rl:test", 2, Duration.ofSeconds(1)));
    }
}
