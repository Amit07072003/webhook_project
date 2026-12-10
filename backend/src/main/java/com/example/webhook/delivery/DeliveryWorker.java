package com.example.webhook.delivery;

import com.example.webhook.delivery.DeliveryService.ClaimedDeliveryJob;
import com.example.webhook.delivery.WebhookHttpSender.HttpSendResult;
import com.example.webhook.rate_limit.RedisRateLimiter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Background worker that reads delivery jobs from a Redis Stream consumer group,
 * processes them in a bounded thread pool, and acknowledges messages only after
 * PostgreSQL state is durably updated.
 */
@Component
@ConditionalOnProperty(name = "app.worker.enabled", havingValue = "true", matchIfMissing = true)
public class DeliveryWorker implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(DeliveryWorker.class);

    private final StringRedisTemplate redisTemplate;
    private final DeliveryService deliveryService;
    private final WebhookHttpSender httpSender;
    private final RedisRateLimiter rateLimiter;
    private final String streamKey;
    private final String consumerGroup;
    private final String consumerName;
    private final int concurrency;
    private final Duration pollTimeout;
    private final Duration leaseDuration;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile boolean groupInitialized = false;
    private ExecutorService workerPool;
    private Thread readerThread;

    public DeliveryWorker(
            StringRedisTemplate redisTemplate,
            DeliveryService deliveryService,
            WebhookHttpSender httpSender,
            RedisRateLimiter rateLimiter,
            @Value("${app.redis.stream-key:webhook:deliveries}") String streamKey,
            @Value("${app.redis.consumer-group:webhook-workers}") String consumerGroup,
            @Value("${app.worker.concurrency:10}") int concurrency,
            @Value("${app.worker.poll-timeout-ms:2000}") long pollTimeoutMs,
            @Value("${app.worker.lease-seconds:60}") long leaseSeconds
    ) {
        this.redisTemplate = redisTemplate;
        this.deliveryService = deliveryService;
        this.httpSender = httpSender;
        this.rateLimiter = rateLimiter;
        this.streamKey = streamKey;
        this.consumerGroup = consumerGroup;
        this.consumerName = "worker-" + UUID.randomUUID().toString().substring(0, 8);
        this.concurrency = Math.max(1, concurrency);
        this.pollTimeout = Duration.ofMillis(Math.max(100L, pollTimeoutMs));
        this.leaseDuration = Duration.ofSeconds(Math.max(10L, leaseSeconds));
    }

    @Override
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        this.workerPool = new ThreadPoolExecutor(
                concurrency,
                concurrency,
                60L,
                TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(concurrency * 4),
                new ThreadPoolExecutor.CallerRunsPolicy()
        );
        this.readerThread = new Thread(this::pollLoop, "webhook-stream-reader");
        this.readerThread.setDaemon(true);
        this.readerThread.start();
        log.info("Started DeliveryWorker consumer={} group={} stream={} concurrency={}",
                consumerName, consumerGroup, streamKey, concurrency);
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        if (readerThread != null) {
            readerThread.interrupt();
        }
        if (workerPool != null) {
            workerPool.shutdown();
            try {
                if (!workerPool.awaitTermination(10, TimeUnit.SECONDS)) {
                    workerPool.shutdownNow();
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                workerPool.shutdownNow();
            }
        }
        log.info("Stopped DeliveryWorker consumer={}", consumerName);
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    private void pollLoop() {
        while (running.get()) {
            try {
                if (!groupInitialized) {
                    ensureConsumerGroup();
                }

                List<MapRecord<String, Object, Object>> records = redisTemplate.opsForStream().read(
                        Consumer.from(consumerGroup, consumerName),
                        StreamReadOptions.empty().count(concurrency),
                        StreamOffset.create(streamKey, ReadOffset.lastConsumed())
                );

                if (records != null && !records.isEmpty()) {
                    for (MapRecord<String, Object, Object> record : records) {
                        workerPool.submit(() -> processRecord(record));
                    }
                } else {
                    sleepQuietly(pollTimeout.toMillis());
                }
            } catch (Exception ex) {
                if (!running.get()) {
                    break;
                }
                groupInitialized = false;
                log.warn("Redis Stream poll error on stream={}", streamKey, ex);
                sleepQuietly(2000L);
            }
        }
    }

    void ensureConsumerGroup() {
        try {
            redisTemplate.opsForStream().createGroup(streamKey, ReadOffset.from("0"), consumerGroup);
            groupInitialized = true;
            log.info("Created Redis consumer group={} on stream={}", consumerGroup, streamKey);
        } catch (Exception ex) {
            if (isBusyGroupError(ex)) {
                groupInitialized = true;
            } else {
                throw ex;
            }
        }
    }

    private boolean isBusyGroupError(Throwable ex) {
        Throwable current = ex;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && message.contains("BUSYGROUP")) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    void processRecord(MapRecord<String, Object, Object> record) {
        UUID deliveryId = parseDeliveryId(record);
        if (deliveryId == null) {
            acknowledge(record);
            return;
        }

        ClaimedDeliveryJob job = deliveryService
                .claimForProcessing(deliveryId, consumerName, leaseDuration)
                .orElse(null);

        if (job == null) {
            // Already claimed, terminal, not due yet, or endpoint deactivated.
            acknowledge(record);
            return;
        }

        String endpointRateKey = "rl:endpoint:" + job.endpointId();
        if (!rateLimiter.allow(endpointRateKey, job.endpointRateLimitPerSecond(), Duration.ofSeconds(1))) {
            // Reschedule without blocking this worker thread or burning a retry attempt.
            deliveryService.rescheduleThrottled(job.deliveryId(), job.claimToken(), Instant.now().plusSeconds(1));
            acknowledge(record);
            return;
        }

        Instant startedAt = Instant.now();
        HttpSendResult result = httpSender.send(
                job.targetUrl(),
                job.eventId(),
                job.eventType(),
                job.serializedBody()
        );
        Instant finishedAt = Instant.now();

        deliveryService.recordAttemptResult(job, result, startedAt, finishedAt);
        // Acknowledge only after PostgreSQL durably records the attempt and next state.
        acknowledge(record);
    }

    private UUID parseDeliveryId(MapRecord<String, Object, Object> record) {
        Object raw = record.getValue().get("deliveryId");
        if (raw == null) {
            log.warn("Skipping Redis record {} with missing deliveryId", record.getId());
            return null;
        }
        try {
            return UUID.fromString(raw.toString());
        } catch (IllegalArgumentException ex) {
            log.warn("Skipping Redis record {} with invalid deliveryId={}", record.getId(), raw);
            return null;
        }
    }

    private void acknowledge(MapRecord<String, Object, Object> record) {
        try {
            redisTemplate.opsForStream().acknowledge(streamKey, consumerGroup, record.getId());
        } catch (Exception ex) {
            log.warn("Failed to XACK recordId={} on stream={}: {}", record.getId(), streamKey, ex.getMessage());
        }
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
