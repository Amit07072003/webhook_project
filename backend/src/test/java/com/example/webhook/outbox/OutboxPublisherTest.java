package com.example.webhook.outbox;

import com.example.webhook.outbox.entity.OutboxEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StringRecord;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutboxPublisherTest {

    @Mock
    private OutboxRepository outboxRepository;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private StreamOperations<String, Object, Object> streamOperations;

    private OutboxPublisher outboxPublisher;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForStream()).thenReturn(streamOperations);
        outboxPublisher = new OutboxPublisher(outboxRepository, redisTemplate, "webhook:deliveries", 50);
    }

    @Test
    void publishPendingBatchMarksRowPublishedAfterRedisConfirms() {
        UUID deliveryId = UUID.randomUUID();
        OutboxEvent outbox = new OutboxEvent(UUID.randomUUID(), deliveryId, "WEBHOOK_DELIVERY", Instant.now().minusSeconds(1));

        when(outboxRepository.findDueUnpublished(any(Instant.class), eq(PageRequest.of(0, 50))))
                .thenReturn(List.of(outbox));
        when(streamOperations.add(any(StringRecord.class))).thenReturn(RecordId.of("1700000000000-0"));

        outboxPublisher.publishPendingBatch();

        assertNotNull(outbox.getPublishedAt());
        assertNull(outbox.getLastError());
        verify(outboxRepository).save(outbox);
    }

    @Test
    void publishSingleBacksOffAndKeepsUnpublishedWhenRedisIsUnavailable() {
        Instant before = Instant.now();
        OutboxEvent outbox = new OutboxEvent(UUID.randomUUID(), UUID.randomUUID(), "WEBHOOK_DELIVERY", before);

        when(streamOperations.add(any(StringRecord.class)))
                .thenThrow(new RedisConnectionFailureException("Redis connection refused"));

        outboxPublisher.publishSingle(outbox);

        assertNull(outbox.getPublishedAt());
        assertEquals(1, outbox.getPublishAttempts());
        assertNotNull(outbox.getLastError());
        assertTrue(outbox.getLastError().contains("RedisConnectionFailureException"));
        assertTrue(outbox.getAvailableAt().isAfter(before.plusSeconds(3)));
        verify(outboxRepository).save(outbox);
    }

    @Test
    void publishSingleTreatsNullRecordIdAsFailure() {
        OutboxEvent outbox = new OutboxEvent(UUID.randomUUID(), UUID.randomUUID(), "WEBHOOK_DELIVERY", Instant.now());
        when(streamOperations.add(any(StringRecord.class))).thenReturn(null);

        outboxPublisher.publishSingle(outbox);

        assertNull(outbox.getPublishedAt());
        assertEquals(1, outbox.getPublishAttempts());
        verify(outboxRepository).save(outbox);
    }

    @Test
    void calculateBackoffSecondsCapsAt300Seconds() {
        assertEquals(5L, outboxPublisher.calculateBackoffSeconds(0));
        assertEquals(10L, outboxPublisher.calculateBackoffSeconds(1));
        assertEquals(20L, outboxPublisher.calculateBackoffSeconds(2));
        assertEquals(300L, outboxPublisher.calculateBackoffSeconds(10));
    }
}
