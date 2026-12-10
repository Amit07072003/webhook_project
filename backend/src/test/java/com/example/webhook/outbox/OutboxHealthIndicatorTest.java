package com.example.webhook.outbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxHealthIndicatorTest {

    @Mock
    private OutboxRepository outboxRepository;

    @Test
    void reportsHealthyWhenNoDelayedOutboxRows() {
        when(outboxRepository.countByPublishedAtIsNull()).thenReturn(2L);
        when(outboxRepository.countByPublishedAtIsNullAndCreatedAtBefore(any(Instant.class))).thenReturn(0L);

        OutboxHealthIndicator indicator = new OutboxHealthIndicator(outboxRepository);
        Health health = indicator.health();

        assertEquals(Status.UP, health.getStatus());
        assertEquals("HEALTHY", health.getDetails().get("queueStatus"));
        assertEquals(2L, health.getDetails().get("pendingCount"));
    }

    @Test
    void reportsDelayedWhenOldUnpublishedRowsExist() {
        when(outboxRepository.countByPublishedAtIsNull()).thenReturn(5L);
        when(outboxRepository.countByPublishedAtIsNullAndCreatedAtBefore(any(Instant.class))).thenReturn(3L);

        OutboxHealthIndicator indicator = new OutboxHealthIndicator(outboxRepository);
        Health health = indicator.health();

        assertEquals(Status.UP, health.getStatus());
        assertEquals("DELAYED", health.getDetails().get("queueStatus"));
        assertEquals(3L, health.getDetails().get("delayedCount"));
    }
}
