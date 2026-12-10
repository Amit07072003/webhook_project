package com.example.webhook.delivery;

import com.example.webhook.delivery.WebhookHttpSender.HttpSendResult;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class RetryPolicyTest {

    private final RetryPolicy policy = new RetryPolicy(5, 5, 2.0, 300);

    @Test
    void classifiesRetryableAndNonRetryableOutcomes() {
        assertTrue(policy.isRetryable(HttpSendResult.fromStatus(500, 50)));
        assertTrue(policy.isRetryable(HttpSendResult.fromStatus(503, 50)));
        assertTrue(policy.isRetryable(HttpSendResult.fromStatus(429, 20)));
        assertTrue(policy.isRetryable(HttpSendResult.fromStatus(408, 20)));
        assertTrue(policy.isRetryable(HttpSendResult.error("TIMEOUT", "timed out", 10000)));

        assertFalse(policy.isRetryable(HttpSendResult.fromStatus(400, 15)));
        assertFalse(policy.isRetryable(HttpSendResult.fromStatus(404, 15)));
        assertFalse(policy.isRetryable(HttpSendResult.error("INTERRUPTED", "interrupted", 1)));
    }

    @Test
    void calculateDelayRespectsBoundsAndMaxCap() {
        for (int i = 0; i < 20; i++) {
            Duration first = policy.calculateDelay(1);
            assertTrue(first.getSeconds() >= 4 && first.getSeconds() <= 6,
                    "Attempt 1 delay should be within jitter bounds of 5s: " + first);

            Duration high = policy.calculateDelay(10);
            assertTrue(high.getSeconds() >= 240 && high.getSeconds() <= 300,
                    "High attempt delay should be capped at 300s: " + high);
        }
    }

    @Test
    void calculateDelayRespectsRetryAfterWithinMaxDelay() {
        assertEquals(Duration.ofSeconds(45), policy.calculateDelay(1, 45L));
        assertEquals(Duration.ofSeconds(300), policy.calculateDelay(1, 900L));
    }
}
