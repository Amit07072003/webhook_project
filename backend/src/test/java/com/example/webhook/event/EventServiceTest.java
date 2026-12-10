package com.example.webhook.event;

import com.example.webhook.common.exception.ResourceNotFoundException;
import com.example.webhook.common.response.PageResponse;
import com.example.webhook.delivery.DeliveryRepository;
import com.example.webhook.delivery.entity.Delivery;
import com.example.webhook.delivery.entity.DeliveryStatus;
import com.example.webhook.endpoint.EndpointRepository;
import com.example.webhook.endpoint.entity.WebhookEndpoint;
import com.example.webhook.event.dto.CreateEventRequest;
import com.example.webhook.event.dto.EventResponse;
import com.example.webhook.event.entity.Event;
import com.example.webhook.outbox.OutboxRepository;
import com.example.webhook.outbox.entity.OutboxEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EventServiceTest {

    @Mock
    private EventRepository eventRepository;

    @Mock
    private EndpointRepository endpointRepository;

    @Mock
    private DeliveryRepository deliveryRepository;

    @Mock
    private OutboxRepository outboxRepository;

    private ObjectMapper objectMapper;
    private EventService eventService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        eventService = new EventService(eventRepository, endpointRepository, deliveryRepository, outboxRepository);
    }

    @Test
    void ingestCreatesEventDeliveriesAndOutboxTogether() {
        UUID userId = UUID.randomUUID();
        WebhookEndpoint ep1 = new WebhookEndpoint(UUID.randomUUID(), userId, "EP1", "http://localhost:9001/a", 10);
        WebhookEndpoint ep2 = new WebhookEndpoint(UUID.randomUUID(), userId, "EP2", "http://localhost:9002/b", 10);
        ObjectNode payload = objectMapper.createObjectNode().put("order_id", "ORD1024");

        when(eventRepository.findByUserIdAndIdempotencyKey(userId, "order-ORD1024")).thenReturn(Optional.empty());
        when(eventRepository.saveAndFlush(any(Event.class))).thenAnswer(inv -> inv.getArgument(0));
        when(endpointRepository.findActiveByUserIdAndEventType(userId, "order.created"))
                .thenReturn(List.of(ep1, ep2));

        EventResponse response = eventService.ingest(
                userId,
                " order-ORD1024 ",
                new CreateEventRequest("order.created", "ecommerce", payload)
        );

        assertFalse(response.deduplicated());
        assertEquals(2L, response.deliveryCount());
        assertEquals("order-ORD1024", response.idempotencyKey());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Delivery>> deliveryCaptor = ArgumentCaptor.forClass(List.class);
        verify(deliveryRepository).saveAll(deliveryCaptor.capture());
        List<Delivery> savedDeliveries = deliveryCaptor.getValue();
        assertEquals(2, savedDeliveries.size());
        assertEquals(DeliveryStatus.PENDING, savedDeliveries.get(0).getStatus());
        assertEquals("http://localhost:9001/a", savedDeliveries.get(0).getEndpointUrlSnapshot());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OutboxEvent>> outboxCaptor = ArgumentCaptor.forClass(List.class);
        verify(outboxRepository).saveAll(outboxCaptor.capture());
        List<OutboxEvent> savedOutbox = outboxCaptor.getValue();
        assertEquals(2, savedOutbox.size());
        assertEquals(EventService.OUTBOX_JOB_WEBHOOK_DELIVERY, savedOutbox.get(0).getJobType());
        assertEquals(savedDeliveries.get(0).getId(), savedOutbox.get(0).getDeliveryId());
    }

    @Test
    void ingestWithNoMatchingEndpointsCreatesEventWithoutDeliveries() {
        UUID userId = UUID.randomUUID();
        ObjectNode payload = objectMapper.createObjectNode().put("order_id", "ORD1025");

        when(eventRepository.saveAndFlush(any(Event.class))).thenAnswer(inv -> inv.getArgument(0));
        when(endpointRepository.findActiveByUserIdAndEventType(userId, "order.cancelled")).thenReturn(List.of());

        EventResponse response = eventService.ingest(
                userId,
                null,
                new CreateEventRequest("order.cancelled", "ecommerce", payload)
        );

        assertFalse(response.deduplicated());
        assertEquals(0L, response.deliveryCount());
        verify(deliveryRepository, never()).saveAll(anyList());
        verify(outboxRepository, never()).saveAll(anyList());
    }

    @Test
    void ingestReturnsExistingEventOnDuplicateIdempotencyKey() {
        UUID userId = UUID.randomUUID();
        UUID existingEventId = UUID.randomUUID();
        ObjectNode payload = objectMapper.createObjectNode().put("order_id", "ORD1024");
        Event existing = new Event(existingEventId, userId, "order.created", "ecommerce", payload, "order-ORD1024");

        when(eventRepository.findByUserIdAndIdempotencyKey(userId, "order-ORD1024")).thenReturn(Optional.of(existing));
        when(deliveryRepository.countByEventId(existingEventId)).thenReturn(3L);

        EventResponse response = eventService.ingest(
                userId,
                "order-ORD1024",
                new CreateEventRequest("order.created", "ecommerce", payload)
        );

        assertTrue(response.deduplicated());
        assertEquals(existingEventId, response.id());
        assertEquals(3L, response.deliveryCount());
        verify(eventRepository, never()).saveAndFlush(any());
        verify(deliveryRepository, never()).saveAll(anyList());
    }

    @Test
    void ingestRecoversFromConcurrentIdempotencyConstraintViolation() {
        UUID userId = UUID.randomUUID();
        UUID existingEventId = UUID.randomUUID();
        ObjectNode payload = objectMapper.createObjectNode().put("order_id", "ORD1024");
        Event existing = new Event(existingEventId, userId, "order.created", "ecommerce", payload, "order-ORD1024");

        when(eventRepository.findByUserIdAndIdempotencyKey(userId, "order-ORD1024"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existing));
        when(eventRepository.saveAndFlush(any(Event.class)))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));
        when(deliveryRepository.countByEventId(existingEventId)).thenReturn(1L);

        EventResponse response = eventService.ingest(
                userId,
                "order-ORD1024",
                new CreateEventRequest("order.created", "ecommerce", payload)
        );

        assertTrue(response.deduplicated());
        assertEquals(existingEventId, response.id());
        assertEquals(1L, response.deliveryCount());
    }

    @Test
    void getEventEnforcesOwnership() {
        UUID userId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        when(eventRepository.findByIdAndUserId(eventId, userId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> eventService.getEvent(userId, eventId));
    }

    @Test
    void listEventsBatchLoadsDeliveryCounts() {
        UUID userId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        ObjectNode payload = objectMapper.createObjectNode().put("order_id", "ORD1");
        Event event = new Event(eventId, userId, "order.created", "ecommerce", payload, null);

        when(eventRepository.findAllByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, 20)))
                .thenReturn(new PageImpl<>(List.of(event), PageRequest.of(0, 20), 1));
        when(deliveryRepository.countByEventIdIn(List.of(eventId)))
                .thenReturn(List.of(new DeliveryRepository.EventDeliveryCount() {
                    @Override
                    public UUID getEventId() {
                        return eventId;
                    }

                    @Override
                    public long getDeliveryCount() {
                        return 2L;
                    }
                }));

        PageResponse<EventResponse> page = eventService.listEvents(userId, 0, 20);
        assertEquals(1, page.items().size());
        assertEquals(2L, page.items().get(0).deliveryCount());
    }
}
