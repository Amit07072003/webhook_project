package com.example.webhook.delivery;

import com.example.webhook.delivery.DeliveryService.ClaimedDeliveryJob;
import com.example.webhook.delivery.WebhookHttpSender.HttpSendResult;
import com.example.webhook.delivery.entity.TriggerType;
import com.example.webhook.rate_limit.RedisRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.StreamOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeliveryWorkerTest {

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private StreamOperations<String, Object, Object> streamOperations;

    @Mock
    private DeliveryService deliveryService;

    @Mock
    private WebhookHttpSender httpSender;

    @Mock
    private RedisRateLimiter rateLimiter;

    private DeliveryWorker worker;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForStream()).thenReturn(streamOperations);
        lenient().when(rateLimiter.allow(anyString(), anyInt(), any())).thenReturn(true);
        worker = new DeliveryWorker(
                redisTemplate,
                deliveryService,
                httpSender,
                rateLimiter,
                "webhook:deliveries",
                "webhook-workers",
                4,
                1000,
                60
        );
    }

    @Test
    void processRecordPersistsResultBeforeAcknowledgingRedis() {
        UUID deliveryId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        RecordId recordId = RecordId.of("1700000000000-0");
        MapRecord<String, Object, Object> record = StreamRecords.newRecord()
                .in("webhook:deliveries")
                .withId(recordId)
                .ofMap(Map.of("deliveryId", deliveryId.toString()));

        ClaimedDeliveryJob job = new ClaimedDeliveryJob(
                deliveryId, UUID.randomUUID(), 1, eventId, "order.created", UUID.randomUUID(), 10, "http://localhost:9000", "{}", TriggerType.AUTOMATIC
        );
        HttpSendResult sendResult = HttpSendResult.fromStatus(200, 25);

        when(deliveryService.claimForProcessing(eq(deliveryId), anyString(), any(Duration.class)))
                .thenReturn(Optional.of(job));
        when(httpSender.send("http://localhost:9000", eventId, "order.created", "{}"))
                .thenReturn(sendResult);

        worker.processRecord(record);

        InOrder order = inOrder(deliveryService, httpSender, streamOperations);
        order.verify(deliveryService).claimForProcessing(eq(deliveryId), anyString(), any(Duration.class));
        order.verify(httpSender).send("http://localhost:9000", eventId, "order.created", "{}");
        order.verify(deliveryService).recordAttemptResult(eq(job), eq(sendResult), any(), any());
        order.verify(streamOperations).acknowledge("webhook:deliveries", "webhook-workers", recordId);
    }

    @Test
    void processRecordDoesNotAcknowledgeWhenDatabasePersistenceFails() {
        UUID deliveryId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        RecordId recordId = RecordId.of("1700000000000-1");
        MapRecord<String, Object, Object> record = StreamRecords.newRecord()
                .in("webhook:deliveries")
                .withId(recordId)
                .ofMap(Map.of("deliveryId", deliveryId.toString()));

        ClaimedDeliveryJob job = new ClaimedDeliveryJob(
                deliveryId, UUID.randomUUID(), 1, eventId, "order.created", UUID.randomUUID(), 10, "http://localhost:9000", "{}", TriggerType.AUTOMATIC
        );
        HttpSendResult sendResult = HttpSendResult.fromStatus(200, 25);

        when(deliveryService.claimForProcessing(eq(deliveryId), anyString(), any(Duration.class)))
                .thenReturn(Optional.of(job));
        when(httpSender.send(any(), any(), any(), any())).thenReturn(sendResult);
        doThrow(new RuntimeException("DB unavailable"))
                .when(deliveryService).recordAttemptResult(any(), any(), any(), any());

        assertThrows(RuntimeException.class, () -> worker.processRecord(record));
        verify(streamOperations, never()).acknowledge(anyString(), anyString(), any(RecordId.class));
    }

    @Test
    void processRecordAcknowledgesDuplicateWhenClaimReturnsEmpty() {
        UUID deliveryId = UUID.randomUUID();
        RecordId recordId = RecordId.of("1700000000000-2");
        MapRecord<String, Object, Object> record = StreamRecords.newRecord()
                .in("webhook:deliveries")
                .withId(recordId)
                .ofMap(Map.of("deliveryId", deliveryId.toString()));

        when(deliveryService.claimForProcessing(eq(deliveryId), anyString(), any(Duration.class)))
                .thenReturn(Optional.empty());

        worker.processRecord(record);

        verifyNoInteractions(httpSender);
        verify(streamOperations).acknowledge("webhook:deliveries", "webhook-workers", recordId);
    }

    @Test
    void processRecordReschedulesWithoutSendingWhenEndpointRateLimited() {
        UUID deliveryId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        UUID claimToken = UUID.randomUUID();
        RecordId recordId = RecordId.of("1700000000000-3");
        MapRecord<String, Object, Object> record = StreamRecords.newRecord()
                .in("webhook:deliveries")
                .withId(recordId)
                .ofMap(Map.of("deliveryId", deliveryId.toString()));

        ClaimedDeliveryJob job = new ClaimedDeliveryJob(
                deliveryId, claimToken, 1, UUID.randomUUID(), "order.created", endpointId, 5, "http://localhost:9000", "{}", TriggerType.AUTOMATIC
        );

        when(deliveryService.claimForProcessing(eq(deliveryId), anyString(), any(Duration.class)))
                .thenReturn(Optional.of(job));
        when(rateLimiter.allow("rl:endpoint:" + endpointId, 5, Duration.ofSeconds(1)))
                .thenReturn(false);

        worker.processRecord(record);

        verifyNoInteractions(httpSender);
        verify(deliveryService).rescheduleThrottled(eq(deliveryId), eq(claimToken), any());
        verify(streamOperations).acknowledge("webhook:deliveries", "webhook-workers", recordId);
    }
}
