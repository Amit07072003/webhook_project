package com.example.webhook.outbox;

import com.example.webhook.outbox.entity.OutboxEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Polls unpublished PostgreSQL outbox rows and publishes minimal delivery job references
 * to Redis Streams. Marks rows published only after Redis confirms the write, and backs off
 * when Redis is unavailable so database records are never lost.
 */
@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final long INITIAL_BACKOFF_SECONDS = 5L;
    private static final long MAX_BACKOFF_SECONDS = 300L;
    private static final int MAX_ERROR_LENGTH = 1000;

    private final OutboxRepository outboxRepository;
    private final StringRedisTemplate redisTemplate;
    private final String streamKey;
    private final int batchSize;

    public OutboxPublisher(
            OutboxRepository outboxRepository,
            StringRedisTemplate redisTemplate,
            @Value("${app.redis.stream-key:webhook:deliveries}") String streamKey,
            @Value("${app.outbox.batch-size:50}") int batchSize
    ) {
        this.outboxRepository = outboxRepository;
        this.redisTemplate = redisTemplate;
        this.streamKey = streamKey;
        this.batchSize = Math.max(1, batchSize);
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:1000}")
    public void publishPendingBatch() {
        Instant now = Instant.now();
        List<OutboxEvent> dueEvents = outboxRepository.findDueUnpublished(now, PageRequest.of(0, batchSize));
        for (OutboxEvent outbox : dueEvents) {
            publishSingle(outbox);
        }
    }

    void publishSingle(OutboxEvent outbox) {
        try {
            Map<String, String> payload = Map.of(
                    "deliveryId", outbox.getDeliveryId().toString(),
                    "jobType", outbox.getJobType()
            );
            RecordId recordId = redisTemplate.opsForStream()
                    .add(StreamRecords.string(payload).withStreamKey(streamKey));

            if (recordId == null) {
                throw new IllegalStateException("Redis Stream add returned null record ID");
            }

            // Persist publishedAt only after Redis confirms the stream entry.
            outbox.markPublished(Instant.now());
            outboxRepository.save(outbox);
        } catch (Exception ex) {
            Instant now = Instant.now();
            long backoffSeconds = calculateBackoffSeconds(outbox.getPublishAttempts());
            String errorMessage = sanitizeError(ex);
            outbox.recordPublishFailure(errorMessage, now.plusSeconds(backoffSeconds));
            outboxRepository.save(outbox);
            log.warn("Outbox publish failed for outboxId={} deliveryId={} attempts={}; retrying in {}s: {}",
                    outbox.getId(), outbox.getDeliveryId(), outbox.getPublishAttempts(), backoffSeconds, errorMessage);
        }
    }

    long calculateBackoffSeconds(int previousAttempts) {
        int shift = Math.min(Math.max(0, previousAttempts), 10);
        long delay = INITIAL_BACKOFF_SECONDS * (1L << shift);
        return Math.min(delay, MAX_BACKOFF_SECONDS);
    }

    private String sanitizeError(Exception ex) {
        String message = ex.getMessage();
        String combined = (message == null || message.isBlank())
                ? ex.getClass().getSimpleName()
                : ex.getClass().getSimpleName() + ": " + message;
        return combined.length() <= MAX_ERROR_LENGTH
                ? combined
                : combined.substring(0, MAX_ERROR_LENGTH);
    }
}
