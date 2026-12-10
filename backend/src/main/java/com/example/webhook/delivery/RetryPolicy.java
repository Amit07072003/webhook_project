package com.example.webhook.delivery;

import com.example.webhook.delivery.WebhookHttpSender.HttpSendResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Defines retry eligibility and exponential backoff with jitter.
 * Attempt 1 is the initial delivery attempt; retries occur up to maxAttempts total.
 */
@Component
public class RetryPolicy {

    private final int maxAttempts;
    private final long initialDelaySeconds;
    private final double multiplier;
    private final long maxDelaySeconds;

    public RetryPolicy(
            @Value("${app.retry.max-attempts:5}") int maxAttempts,
            @Value("${app.retry.initial-delay-seconds:5}") long initialDelaySeconds,
            @Value("${app.retry.multiplier:2.0}") double multiplier,
            @Value("${app.retry.max-delay-seconds:300}") long maxDelaySeconds
    ) {
        this.maxAttempts = Math.max(1, maxAttempts);
        this.initialDelaySeconds = Math.max(1L, initialDelaySeconds);
        this.multiplier = Math.max(1.0, multiplier);
        this.maxDelaySeconds = Math.max(this.initialDelaySeconds, maxDelaySeconds);
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public boolean isRetryable(HttpSendResult result) {
        if (result.httpStatus() == null) {
            // Connection failures, DNS issues, and timeouts are transient.
            return !"INTERRUPTED".equals(result.errorType());
        }
        int status = result.httpStatus();
        return status == 408 || status == 429 || (status >= 500 && status <= 599);
    }

    public boolean hasAttemptsRemaining(int currentAttemptCount) {
        return currentAttemptCount < maxAttempts;
    }

    /**
     * Computes delay = min(initialDelay * multiplier^(attemptNumber - 1), maxDelay) with +/-20% jitter,
     * respecting a valid Retry-After header (clamped to maxDelaySeconds) when present.
     */
    public Duration calculateDelay(int attemptNumber) {
        return calculateDelay(attemptNumber, null);
    }

    public Duration calculateDelay(int attemptNumber, Long retryAfterSeconds) {
        if (retryAfterSeconds != null && retryAfterSeconds > 0) {
            return Duration.ofSeconds(Math.min(retryAfterSeconds, maxDelaySeconds));
        }

        int exponent = Math.max(0, attemptNumber - 1);
        double rawSeconds = initialDelaySeconds * Math.pow(multiplier, exponent);
        long cappedSeconds = Math.min(Math.round(rawSeconds), maxDelaySeconds);

        double jitterFactor = 0.8 + (ThreadLocalRandom.current().nextDouble() * 0.4);
        long jitteredSeconds = Math.max(1L, Math.round(cappedSeconds * jitterFactor));
        return Duration.ofSeconds(Math.min(jitteredSeconds, maxDelaySeconds));
    }
}
