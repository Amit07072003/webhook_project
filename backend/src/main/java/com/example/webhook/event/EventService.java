package com.example.webhook.event;

import com.example.webhook.common.exception.ResourceNotFoundException;
import com.example.webhook.common.response.PageResponse;
import com.example.webhook.delivery.DeliveryRepository;
import com.example.webhook.delivery.entity.Delivery;
import com.example.webhook.endpoint.EndpointRepository;
import com.example.webhook.endpoint.entity.WebhookEndpoint;
import com.example.webhook.event.dto.CreateEventRequest;
import com.example.webhook.event.dto.EventResponse;
import com.example.webhook.event.entity.Event;
import com.example.webhook.outbox.OutboxRepository;
import com.example.webhook.outbox.entity.OutboxEvent;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Handles authenticated event ingestion with tenant-scoped idempotency
 * and transactional creation of matching deliveries and outbox jobs.
 */
@Service
public class EventService {

    public static final String OUTBOX_JOB_WEBHOOK_DELIVERY = "WEBHOOK_DELIVERY";
    private static final int MAX_PAGE_SIZE = 100;

    private final EventRepository eventRepository;
    private final EndpointRepository endpointRepository;
    private final DeliveryRepository deliveryRepository;
    private final OutboxRepository outboxRepository;

    public EventService(
            EventRepository eventRepository,
            EndpointRepository endpointRepository,
            DeliveryRepository deliveryRepository,
            OutboxRepository outboxRepository
    ) {
        this.eventRepository = eventRepository;
        this.endpointRepository = endpointRepository;
        this.deliveryRepository = deliveryRepository;
        this.outboxRepository = outboxRepository;
    }

    // Save the event, matching deliveries, and outbox rows in one transaction so a crash cannot lose jobs.
    @Transactional
    public EventResponse ingest(UUID userId, String rawIdempotencyKey, CreateEventRequest request) {
        String idempotencyKey = normalizeOptionalKey(rawIdempotencyKey);
        if (idempotencyKey != null) {
            Optional<Event> existing = eventRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
            if (existing.isPresent()) {
                Event event = existing.get();
                long deliveryCount = deliveryRepository.countByEventId(event.getId());
                return toResponse(event, deliveryCount, true);
            }
        }

        String normalizedEventType = request.eventType().trim();
        Event newEvent = new Event(
                UUID.randomUUID(),
                userId,
                normalizedEventType,
                request.source().trim(),
                request.payload(),
                idempotencyKey
        );

        Event savedEvent;
        try {
            savedEvent = eventRepository.saveAndFlush(newEvent);
        } catch (DataIntegrityViolationException ex) {
            // Concurrent request with the same (userId, idempotencyKey) committed first.
            if (idempotencyKey != null) {
                Optional<Event> existing = eventRepository.findByUserIdAndIdempotencyKey(userId, idempotencyKey);
                if (existing.isPresent()) {
                    Event event = existing.get();
                    long deliveryCount = deliveryRepository.countByEventId(event.getId());
                    return toResponse(event, deliveryCount, true);
                }
            }
            throw ex;
        }

        List<WebhookEndpoint> matchingEndpoints = endpointRepository
                .findActiveByUserIdAndEventType(userId, normalizedEventType);

        if (matchingEndpoints.isEmpty()) {
            return toResponse(savedEvent, 0L, false);
        }

        Instant now = Instant.now();
        List<Delivery> deliveries = new ArrayList<>(matchingEndpoints.size());
        List<OutboxEvent> outboxEvents = new ArrayList<>(matchingEndpoints.size());

        for (WebhookEndpoint endpoint : matchingEndpoints) {
            UUID deliveryId = UUID.randomUUID();
            deliveries.add(new Delivery(
                    deliveryId,
                    savedEvent.getId(),
                    endpoint.getId(),
                    endpoint.getUrl(),
                    now
            ));
            outboxEvents.add(new OutboxEvent(
                    UUID.randomUUID(),
                    deliveryId,
                    OUTBOX_JOB_WEBHOOK_DELIVERY,
                    now
            ));
        }

        deliveryRepository.saveAll(deliveries);
        outboxRepository.saveAll(outboxEvents);

        return toResponse(savedEvent, deliveries.size(), false);
    }

    @Transactional(readOnly = true)
    public PageResponse<EventResponse> listEvents(UUID userId, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);

        Page<Event> eventPage = eventRepository.findAllByUserIdOrderByCreatedAtDesc(
                userId,
                PageRequest.of(safePage, safeSize)
        );

        List<UUID> eventIds = eventPage.getContent().stream()
                .map(Event::getId)
                .toList();

        Map<UUID, Long> countsByEventId = eventIds.isEmpty()
                ? Map.of()
                : deliveryRepository.countByEventIdIn(eventIds).stream()
                        .collect(Collectors.toMap(
                                DeliveryRepository.EventDeliveryCount::getEventId,
                                DeliveryRepository.EventDeliveryCount::getDeliveryCount
                        ));

        Page<EventResponse> mapped = eventPage.map(event -> toResponse(
                event,
                countsByEventId.getOrDefault(event.getId(), 0L),
                false
        ));
        return PageResponse.from(mapped);
    }

    @Transactional(readOnly = true)
    public EventResponse getEvent(UUID userId, UUID eventId) {
        Event event = eventRepository.findByIdAndUserId(eventId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
        long deliveryCount = deliveryRepository.countByEventId(event.getId());
        return toResponse(event, deliveryCount, false);
    }

    private String normalizeOptionalKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.length() > 255) {
            throw new IllegalArgumentException("Idempotency-Key must not exceed 255 characters");
        }
        return trimmed;
    }

    private EventResponse toResponse(Event event, long deliveryCount, boolean deduplicated) {
        return new EventResponse(
                event.getId(),
                event.getEventType(),
                event.getSource(),
                event.getPayload(),
                event.getIdempotencyKey(),
                deliveryCount,
                deduplicated,
                event.getCreatedAt()
        );
    }
}
