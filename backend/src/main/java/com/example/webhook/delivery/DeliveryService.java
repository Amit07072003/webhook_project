package com.example.webhook.delivery;

import com.example.webhook.common.exception.DuplicateResourceException;
import com.example.webhook.common.exception.ResourceNotFoundException;
import com.example.webhook.common.response.PageResponse;
import com.example.webhook.delivery.WebhookHttpSender.HttpSendResult;
import com.example.webhook.delivery.dto.DeliveryAttemptResponse;
import com.example.webhook.delivery.dto.DeliveryDetailResponse;
import com.example.webhook.delivery.dto.DeliveryResponse;
import com.example.webhook.delivery.entity.Delivery;
import com.example.webhook.delivery.entity.DeliveryAttempt;
import com.example.webhook.delivery.entity.DeliveryStatus;
import com.example.webhook.delivery.entity.TriggerType;
import com.example.webhook.endpoint.EndpointRepository;
import com.example.webhook.endpoint.entity.EndpointStatus;
import com.example.webhook.endpoint.entity.WebhookEndpoint;
import com.example.webhook.event.EventRepository;
import com.example.webhook.event.EventService;
import com.example.webhook.event.entity.Event;
import com.example.webhook.outbox.OutboxRepository;
import com.example.webhook.outbox.entity.OutboxEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Coordinates atomic delivery claiming, result persistence, and user-scoped delivery queries.
 * Database transactions are kept short so external HTTP calls never hold row locks.
 */
@Service
public class DeliveryService {

    private static final Logger log = LoggerFactory.getLogger(DeliveryService.class);
    private static final int MAX_ERROR_LENGTH = 1000;
    private static final int MAX_PAGE_SIZE = 100;

    private final DeliveryRepository deliveryRepository;
    private final DeliveryAttemptRepository attemptRepository;
    private final EventRepository eventRepository;
    private final EndpointRepository endpointRepository;
    private final OutboxRepository outboxRepository;
    private final RetryPolicy retryPolicy;
    private final ObjectMapper objectMapper;

    public DeliveryService(
            DeliveryRepository deliveryRepository,
            DeliveryAttemptRepository attemptRepository,
            EventRepository eventRepository,
            EndpointRepository endpointRepository,
            OutboxRepository outboxRepository,
            RetryPolicy retryPolicy,
            ObjectMapper objectMapper
    ) {
        this.deliveryRepository = deliveryRepository;
        this.attemptRepository = attemptRepository;
        this.eventRepository = eventRepository;
        this.endpointRepository = endpointRepository;
        this.outboxRepository = outboxRepository;
        this.retryPolicy = retryPolicy;
        this.objectMapper = objectMapper;
    }

    /**
     * Atomically claims a due delivery in PostgreSQL and builds the payload for outbound HTTP delivery.
     * Returns empty if the delivery is already claimed, not due, terminal, or its endpoint is inactive.
     */
    @Transactional
    public Optional<ClaimedDeliveryJob> claimForProcessing(
            UUID deliveryId,
            String workerId,
            Duration leaseDuration
    ) {
        Instant now = Instant.now();
        UUID claimToken = UUID.randomUUID();
        int updated = deliveryRepository.claimDelivery(
                deliveryId,
                workerId,
                now.plus(leaseDuration),
                claimToken,
                now
        );
        if (updated == 0) {
            return Optional.empty();
        }

        Delivery delivery = deliveryRepository.findByIdAndClaimToken(deliveryId, claimToken)
                .orElse(null);
        if (delivery == null) {
            return Optional.empty();
        }

        Optional<WebhookEndpoint> endpointOpt = endpointRepository.findById(delivery.getEndpointId());
        if (endpointOpt.isEmpty() || endpointOpt.get().getStatus() != EndpointStatus.ACTIVE) {
            delivery.markCancelled("Endpoint is inactive or deleted");
            deliveryRepository.save(delivery);
            return Optional.empty();
        }

        Event event = eventRepository.findById(delivery.getEventId())
                .orElseThrow(() -> new IllegalStateException("Event missing for delivery " + deliveryId));

        String jsonBody = serializeOutgoingPayload(event);
        TriggerType triggerType = (delivery.getManualRetryAt() != null
                && delivery.getManualRetryAt().equals(delivery.getNextAttemptAt()))
                ? TriggerType.MANUAL
                : TriggerType.AUTOMATIC;

        return Optional.of(new ClaimedDeliveryJob(
                delivery.getId(),
                claimToken,
                delivery.getAttemptCount(),
                event.getId(),
                event.getEventType(),
                delivery.getEndpointId(),
                endpointOpt.get().getRateLimitPerSecond(),
                delivery.getEndpointUrlSnapshot(),
                jsonBody,
                triggerType
        ));
    }

    /**
     * Reschedules a delivery throttled by endpoint-level rate limiting without burning an attempt.
     */
    @Transactional
    public void rescheduleThrottled(UUID deliveryId, UUID claimToken, Instant nextAttemptAt) {
        deliveryRepository.findByIdAndClaimToken(deliveryId, claimToken).ifPresent(delivery -> {
            delivery.rescheduleThrottled(nextAttemptAt);
            deliveryRepository.save(delivery);
        });
    }

    /**
     * Records the delivery attempt and updates delivery state only if the claim token still matches,
     * preventing stale workers from overwriting a newer claim.
     */
    @Transactional
    public void recordAttemptResult(
            ClaimedDeliveryJob job,
            HttpSendResult result,
            Instant startedAt,
            Instant finishedAt
    ) {
        Optional<Delivery> deliveryOpt = deliveryRepository.findByIdAndClaimToken(job.deliveryId(), job.claimToken());
        if (deliveryOpt.isEmpty()) {
            log.warn("Stale claim ignored for deliveryId={} claimToken={}", job.deliveryId(), job.claimToken());
            return;
        }

        Delivery delivery = deliveryOpt.get();
        String safeError = truncate(buildErrorSummary(result));

        DeliveryAttempt attempt = new DeliveryAttempt(
                UUID.randomUUID(),
                delivery.getId(),
                job.attemptNumber(),
                result.httpStatus(),
                result.responseTimeMs(),
                result.errorType(),
                safeError,
                startedAt,
                finishedAt,
                job.triggerType()
        );
        attemptRepository.save(attempt);

        if (result.is2xx()) {
            delivery.markSuccess(result.httpStatus(), result.responseTimeMs());
        } else if (retryPolicy.isRetryable(result)) {
            if (retryPolicy.hasAttemptsRemaining(delivery.getAttemptCount())) {
                Duration delay = retryPolicy.calculateDelay(delivery.getAttemptCount(), result.retryAfterSeconds());
                delivery.scheduleRetry(result.httpStatus(), result.responseTimeMs(), safeError, finishedAt.plus(delay));
            } else {
                delivery.markDeadLetter(result.httpStatus(), result.responseTimeMs(), safeError);
            }
        } else {
            delivery.markFailed(result.httpStatus(), result.responseTimeMs(), safeError);
        }

        deliveryRepository.save(delivery);
    }

    @Transactional(readOnly = true)
    public PageResponse<DeliveryResponse> listDeliveries(
            UUID userId,
            DeliveryStatus status,
            UUID endpointId,
            String eventType,
            Instant from,
            Instant to,
            int page,
            int size
    ) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);
        String normalizedEventType = (eventType == null || eventType.isBlank()) ? null : eventType.trim();

        Page<Delivery> deliveries = deliveryRepository.findUserDeliveries(
                userId,
                status,
                endpointId,
                normalizedEventType,
                from,
                to,
                PageRequest.of(safePage, safeSize)
        );

        List<UUID> eventIds = deliveries.getContent().stream()
                .map(Delivery::getEventId)
                .distinct()
                .toList();

        Map<UUID, String> eventTypesById = eventIds.isEmpty()
                ? Map.of()
                : eventRepository.findAllById(eventIds).stream()
                        .collect(Collectors.toMap(Event::getId, Event::getEventType));

        Page<DeliveryResponse> mapped = deliveries.map(delivery ->
                toResponse(delivery, eventTypesById.getOrDefault(delivery.getEventId(), ""))
        );
        return PageResponse.from(mapped);
    }

    @Transactional(readOnly = true)
    public DeliveryDetailResponse getDeliveryDetail(UUID userId, UUID deliveryId) {
        Delivery delivery = deliveryRepository.findByIdAndUserId(deliveryId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery not found"));

        Event event = eventRepository.findById(delivery.getEventId())
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));

        List<DeliveryAttemptResponse> attempts = attemptRepository
                .findAllByDeliveryIdOrderByAttemptNumberAsc(deliveryId)
                .stream()
                .map(this::toAttemptResponse)
                .toList();

        return new DeliveryDetailResponse(toResponse(delivery, event.getEventType()), attempts);
    }

    @Transactional(readOnly = true)
    public PageResponse<DeliveryResponse> listDeadLetterDeliveries(UUID userId, int page, int size) {
        return listDeliveries(userId, DeliveryStatus.DEAD_LETTER, null, null, null, null, page, size);
    }

    /**
     * Atomically re-queues a terminal DEAD_LETTER or FAILED delivery for manual retry
     * without erasing prior attempt history. Concurrent clicks are rejected with 409 Conflict.
     */
    @Transactional
    public DeliveryResponse manualRetry(UUID userId, UUID deliveryId) {
        Delivery delivery = deliveryRepository.findByIdAndUserId(deliveryId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery not found"));

        WebhookEndpoint endpoint = endpointRepository.findById(delivery.getEndpointId())
                .orElseThrow(() -> new IllegalArgumentException("Cannot retry delivery for a missing endpoint"));
        if (endpoint.getStatus() != EndpointStatus.ACTIVE) {
            throw new IllegalArgumentException("Cannot retry delivery for an inactive or deleted endpoint");
        }

        Instant now = Instant.now();
        int updated = deliveryRepository.triggerManualRetry(deliveryId, userId, now);
        if (updated == 0) {
            throw new DuplicateResourceException("Delivery is already queued or not in a retryable state");
        }

        outboxRepository.save(new OutboxEvent(
                UUID.randomUUID(),
                deliveryId,
                EventService.OUTBOX_JOB_WEBHOOK_DELIVERY,
                now
        ));

        Delivery refreshed = deliveryRepository.findByIdAndUserId(deliveryId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Delivery not found"));
        Event event = eventRepository.findById(refreshed.getEventId())
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
        return toResponse(refreshed, event.getEventType());
    }

    private String serializeOutgoingPayload(Event event) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("event_id", event.getId().toString());
        body.put("event_type", event.getEventType());
        body.put("source", event.getSource());
        body.put("payload", event.getPayload());
        body.put("created_at", event.getCreatedAt());
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize webhook payload for event " + event.getId(), ex);
        }
    }

    private String buildErrorSummary(HttpSendResult result) {
        if (result.is2xx()) {
            return null;
        }
        if (result.errorMessage() != null) {
            return result.errorType() + ": " + result.errorMessage();
        }
        if (result.httpStatus() != null) {
            return "HTTP " + result.httpStatus();
        }
        return "Delivery failed";
    }

    private String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= MAX_ERROR_LENGTH ? value : value.substring(0, MAX_ERROR_LENGTH);
    }

    private DeliveryResponse toResponse(Delivery delivery, String eventType) {
        return new DeliveryResponse(
                delivery.getId(),
                delivery.getEventId(),
                eventType,
                delivery.getEndpointId(),
                delivery.getEndpointUrlSnapshot(),
                delivery.getStatus(),
                delivery.getAttemptCount(),
                delivery.getNextAttemptAt(),
                delivery.getLastHttpStatus(),
                delivery.getLastError(),
                delivery.getResponseTimeMs(),
                delivery.getCreatedAt(),
                delivery.getUpdatedAt()
        );
    }

    private DeliveryAttemptResponse toAttemptResponse(DeliveryAttempt attempt) {
        return new DeliveryAttemptResponse(
                attempt.getId(),
                attempt.getAttemptNumber(),
                attempt.getHttpStatus(),
                attempt.getResponseTimeMs(),
                attempt.getErrorType(),
                attempt.getErrorMessage(),
                attempt.getStartedAt(),
                attempt.getFinishedAt(),
                attempt.getTriggerType()
        );
    }

    public record ClaimedDeliveryJob(
            UUID deliveryId,
            UUID claimToken,
            int attemptNumber,
            UUID eventId,
            String eventType,
            UUID endpointId,
            int endpointRateLimitPerSecond,
            String targetUrl,
            String serializedBody,
            TriggerType triggerType
    ) {
    }
}
