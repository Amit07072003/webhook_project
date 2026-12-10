package com.example.webhook.delivery;

import com.example.webhook.common.exception.DuplicateResourceException;
import com.example.webhook.delivery.DeliveryService.ClaimedDeliveryJob;
import com.example.webhook.delivery.WebhookHttpSender.HttpSendResult;
import com.example.webhook.delivery.dto.DeliveryResponse;
import com.example.webhook.delivery.entity.Delivery;
import com.example.webhook.delivery.entity.DeliveryAttempt;
import com.example.webhook.delivery.entity.DeliveryStatus;
import com.example.webhook.delivery.entity.TriggerType;
import com.example.webhook.endpoint.EndpointRepository;
import com.example.webhook.endpoint.entity.EndpointStatus;
import com.example.webhook.endpoint.entity.WebhookEndpoint;
import com.example.webhook.event.EventRepository;
import com.example.webhook.event.entity.Event;
import com.example.webhook.outbox.OutboxRepository;
import com.example.webhook.outbox.entity.OutboxEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DeliveryServiceTest {

    @Mock
    private DeliveryRepository deliveryRepository;

    @Mock
    private DeliveryAttemptRepository attemptRepository;

    @Mock
    private EventRepository eventRepository;

    @Mock
    private EndpointRepository endpointRepository;

    @Mock
    private OutboxRepository outboxRepository;

    private RetryPolicy retryPolicy;
    private ObjectMapper objectMapper;
    private DeliveryService deliveryService;

    @BeforeEach
    void setUp() {
        retryPolicy = new RetryPolicy(5, 5, 2.0, 300);
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        deliveryService = new DeliveryService(
                deliveryRepository,
                attemptRepository,
                eventRepository,
                endpointRepository,
                outboxRepository,
                retryPolicy,
                objectMapper
        );
    }

    @Test
    void claimForProcessingReturnsEmptyWhenCompetingWorkerClaimsFirst() {
        UUID deliveryId = UUID.randomUUID();
        when(deliveryRepository.claimDelivery(eq(deliveryId), eq("worker-1"), any(), any(), any())).thenReturn(0);

        Optional<ClaimedDeliveryJob> claimed = deliveryService.claimForProcessing(
                deliveryId, "worker-1", Duration.ofSeconds(60)
        );

        assertTrue(claimed.isEmpty());
        verify(deliveryRepository, never()).findByIdAndClaimToken(any(), any());
    }

    @Test
    void claimForProcessingCancelsDeliveryWhenEndpointIsInactive() {
        UUID deliveryId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Delivery delivery = new Delivery(deliveryId, eventId, endpointId, "http://localhost:9000/hook", Instant.now());
        WebhookEndpoint inactiveEndpoint = new WebhookEndpoint(endpointId, userId, "Hook", "http://localhost:9000/hook", 10);
        inactiveEndpoint.updateConfiguration("Hook", "http://localhost:9000/hook", EndpointStatus.INACTIVE, 10);

        when(deliveryRepository.claimDelivery(eq(deliveryId), eq("worker-1"), any(), any(), any())).thenReturn(1);
        when(deliveryRepository.findByIdAndClaimToken(eq(deliveryId), any())).thenReturn(Optional.of(delivery));
        when(endpointRepository.findById(endpointId)).thenReturn(Optional.of(inactiveEndpoint));

        Optional<ClaimedDeliveryJob> claimed = deliveryService.claimForProcessing(
                deliveryId, "worker-1", Duration.ofSeconds(60)
        );

        assertTrue(claimed.isEmpty());
        assertEquals(DeliveryStatus.CANCELLED, delivery.getStatus());
        verify(deliveryRepository).save(delivery);
    }

    @Test
    void recordAttemptResultMarksSuccessOn2xx() {
        UUID deliveryId = UUID.randomUUID();
        UUID claimToken = UUID.randomUUID();
        Delivery delivery = new Delivery(deliveryId, UUID.randomUUID(), UUID.randomUUID(), "http://localhost:9000", Instant.now());
        when(deliveryRepository.findByIdAndClaimToken(deliveryId, claimToken)).thenReturn(Optional.of(delivery));

        ClaimedDeliveryJob job = new ClaimedDeliveryJob(
                deliveryId, claimToken, 1, UUID.randomUUID(), "order.created", UUID.randomUUID(), 10, "http://localhost:9000", "{}", TriggerType.AUTOMATIC
        );
        Instant start = Instant.now();
        deliveryService.recordAttemptResult(job, HttpSendResult.fromStatus(200, 42), start, start.plusMillis(42));

        assertEquals(DeliveryStatus.SUCCESS, delivery.getStatus());
        assertEquals(200, delivery.getLastHttpStatus());
        verify(attemptRepository).save(any(DeliveryAttempt.class));
        verify(deliveryRepository).save(delivery);
    }

    @Test
    void recordAttemptResultSchedulesRetryOn5xxWhenAttemptsRemain() {
        UUID deliveryId = UUID.randomUUID();
        UUID claimToken = UUID.randomUUID();
        Delivery delivery = new Delivery(deliveryId, UUID.randomUUID(), UUID.randomUUID(), "http://localhost:9000", Instant.now());
        when(deliveryRepository.findByIdAndClaimToken(deliveryId, claimToken)).thenReturn(Optional.of(delivery));

        ClaimedDeliveryJob job = new ClaimedDeliveryJob(
                deliveryId, claimToken, 1, UUID.randomUUID(), "order.created", UUID.randomUUID(), 10, "http://localhost:9000", "{}", TriggerType.AUTOMATIC
        );
        Instant now = Instant.now();
        deliveryService.recordAttemptResult(job, HttpSendResult.fromStatus(500, 120), now, now.plusMillis(120));

        assertEquals(DeliveryStatus.RETRY_SCHEDULED, delivery.getStatus());
        assertTrue(delivery.getNextAttemptAt().isAfter(now));
    }

    @Test
    void recordAttemptResultMovesToDeadLetterWhenMaxAttemptsExhausted() throws Exception {
        UUID deliveryId = UUID.randomUUID();
        UUID claimToken = UUID.randomUUID();
        Delivery delivery = new Delivery(deliveryId, UUID.randomUUID(), UUID.randomUUID(), "http://localhost:9000", Instant.now());
        var field = Delivery.class.getDeclaredField("attemptCount");
        field.setAccessible(true);
        field.setInt(delivery, 5);

        when(deliveryRepository.findByIdAndClaimToken(deliveryId, claimToken)).thenReturn(Optional.of(delivery));

        ClaimedDeliveryJob job = new ClaimedDeliveryJob(
                deliveryId, claimToken, 5, UUID.randomUUID(), "order.created", UUID.randomUUID(), 10, "http://localhost:9000", "{}", TriggerType.AUTOMATIC
        );
        Instant now = Instant.now();
        deliveryService.recordAttemptResult(job, HttpSendResult.fromStatus(502, 100), now, now.plusMillis(100));

        assertEquals(DeliveryStatus.DEAD_LETTER, delivery.getStatus());
    }

    @Test
    void recordAttemptResultMarksFailedOnNonRetryable4xx() {
        UUID deliveryId = UUID.randomUUID();
        UUID claimToken = UUID.randomUUID();
        Delivery delivery = new Delivery(deliveryId, UUID.randomUUID(), UUID.randomUUID(), "http://localhost:9000", Instant.now());
        when(deliveryRepository.findByIdAndClaimToken(deliveryId, claimToken)).thenReturn(Optional.of(delivery));

        ClaimedDeliveryJob job = new ClaimedDeliveryJob(
                deliveryId, claimToken, 1, UUID.randomUUID(), "order.created", UUID.randomUUID(), 10, "http://localhost:9000", "{}", TriggerType.AUTOMATIC
        );
        Instant now = Instant.now();
        deliveryService.recordAttemptResult(job, HttpSendResult.fromStatus(400, 30), now, now.plusMillis(30));

        assertEquals(DeliveryStatus.FAILED, delivery.getStatus());
    }

    @Test
    void recordAttemptResultIgnoresStaleClaimToken() {
        UUID deliveryId = UUID.randomUUID();
        UUID staleToken = UUID.randomUUID();
        when(deliveryRepository.findByIdAndClaimToken(deliveryId, staleToken)).thenReturn(Optional.empty());

        ClaimedDeliveryJob job = new ClaimedDeliveryJob(
                deliveryId, staleToken, 1, UUID.randomUUID(), "order.created", UUID.randomUUID(), 10, "http://localhost:9000", "{}", TriggerType.AUTOMATIC
        );
        Instant now = Instant.now();
        deliveryService.recordAttemptResult(job, HttpSendResult.fromStatus(200, 10), now, now);

        verify(attemptRepository, never()).save(any());
        verify(deliveryRepository, never()).save(any());
    }

    @Test
    void manualRetryQueuesOutboxWhenDeliveryIsDeadLetter() {
        UUID userId = UUID.randomUUID();
        UUID deliveryId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();

        Delivery delivery = new Delivery(deliveryId, eventId, endpointId, "http://localhost:9000", Instant.now());
        WebhookEndpoint endpoint = new WebhookEndpoint(endpointId, userId, "Hook", "http://localhost:9000", 10);
        Event event = new Event(eventId, userId, "order.created", "shop", objectMapper.createObjectNode(), null);

        when(deliveryRepository.findByIdAndUserId(deliveryId, userId)).thenReturn(Optional.of(delivery));
        when(endpointRepository.findById(endpointId)).thenReturn(Optional.of(endpoint));
        when(deliveryRepository.triggerManualRetry(eq(deliveryId), eq(userId), any())).thenReturn(1);
        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));

        DeliveryResponse response = deliveryService.manualRetry(userId, deliveryId);

        assertEquals(deliveryId, response.id());
        verify(outboxRepository).save(any(OutboxEvent.class));
    }

    @Test
    void manualRetryRejectsConcurrentOrNonRetryableState() {
        UUID userId = UUID.randomUUID();
        UUID deliveryId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();

        Delivery delivery = new Delivery(deliveryId, UUID.randomUUID(), endpointId, "http://localhost:9000", Instant.now());
        WebhookEndpoint endpoint = new WebhookEndpoint(endpointId, userId, "Hook", "http://localhost:9000", 10);

        when(deliveryRepository.findByIdAndUserId(deliveryId, userId)).thenReturn(Optional.of(delivery));
        when(endpointRepository.findById(endpointId)).thenReturn(Optional.of(endpoint));
        when(deliveryRepository.triggerManualRetry(eq(deliveryId), eq(userId), any())).thenReturn(0);

        assertThrows(DuplicateResourceException.class, () -> deliveryService.manualRetry(userId, deliveryId));
        verify(outboxRepository, never()).save(any());
    }
}
