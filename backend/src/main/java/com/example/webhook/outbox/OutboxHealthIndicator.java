package com.example.webhook.outbox;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Exposes outbox backlog and delay status via /actuator/health so delayed Redis publishing
 * is visible to operators without discarding database records.
 */
@Component
public class OutboxHealthIndicator implements HealthIndicator {

    private static final Duration DELAY_THRESHOLD = Duration.ofSeconds(30);

    private final OutboxRepository outboxRepository;

    public OutboxHealthIndicator(OutboxRepository outboxRepository) {
        this.outboxRepository = outboxRepository;
    }

    @Override
    public Health health() {
        long pendingCount = outboxRepository.countByPublishedAtIsNull();
        long delayedCount = outboxRepository.countByPublishedAtIsNullAndCreatedAtBefore(
                Instant.now().minus(DELAY_THRESHOLD)
        );

        Health.Builder builder = Health.up()
                .withDetail("pendingCount", pendingCount)
                .withDetail("delayedCount", delayedCount);

        if (delayedCount > 0) {
            builder.withDetail("queueStatus", "DELAYED");
        } else {
            builder.withDetail("queueStatus", "HEALTHY");
        }
        return builder.build();
    }
}
