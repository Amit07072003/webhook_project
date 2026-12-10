package com.example.webhook.delivery;

import com.example.webhook.delivery.entity.Delivery;
import com.example.webhook.event.EventService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Periodically scans PostgreSQL for due RETRY_SCHEDULED deliveries, expired PROCESSING leases,
 * and stale PENDING deliveries (e.g. after Redis restarts), and re-enqueues them to Redis Streams.
 */
@Component
public class RetryScheduler {

    private static final Logger log = LoggerFactory.getLogger(RetryScheduler.class);
    private static final Duration STALE_PENDING_AGE = Duration.ofSeconds(30);

    private final DeliveryRepository deliveryRepository;
    private final StringRedisTemplate redisTemplate;
    private final String streamKey;
    private final int batchSize;

    public RetryScheduler(
            DeliveryRepository deliveryRepository,
            StringRedisTemplate redisTemplate,
            @Value("${app.redis.stream-key:webhook:deliveries}") String streamKey,
            @Value("${app.retry.batch-size:50}") int batchSize
    ) {
        this.deliveryRepository = deliveryRepository;
        this.redisTemplate = redisTemplate;
        this.streamKey = streamKey;
        this.batchSize = Math.max(1, batchSize);
    }

    @Scheduled(fixedDelayString = "${app.retry.scheduler-interval-ms:2000}")
    public void enqueueDueRetriesAndRecover() {
        Instant now = Instant.now();
        Instant staleCutoff = now.minus(STALE_PENDING_AGE);

        List<Delivery> due = deliveryRepository.findRecoverableDeliveries(
                now,
                staleCutoff,
                PageRequest.of(0, batchSize)
        );

        for (Delivery delivery : due) {
            try {
                Map<String, String> payload = Map.of(
                        "deliveryId", delivery.getId().toString(),
                        "jobType", EventService.OUTBOX_JOB_WEBHOOK_DELIVERY
                );
                redisTemplate.opsForStream().add(StreamRecords.string(payload).withStreamKey(streamKey));
            } catch (Exception ex) {
                log.warn("RetryScheduler failed to enqueue deliveryId={} (will retry on next tick): {}",
                        delivery.getId(), ex.getMessage());
                // Stop early if Redis is down so we don't spam connection errors for every item.
                break;
            }
        }
    }
}
