package com.example.webhook.endpoint;

import com.example.webhook.common.exception.ResourceNotFoundException;
import com.example.webhook.common.validation.WebhookUrlValidator;
import com.example.webhook.delivery.DeliveryRepository;
import com.example.webhook.endpoint.dto.CreateEndpointRequest;
import com.example.webhook.endpoint.dto.EndpointResponse;
import com.example.webhook.endpoint.dto.EndpointStatsResponse;
import com.example.webhook.endpoint.dto.UpdateEndpointRequest;
import com.example.webhook.endpoint.dto.UpdateSubscriptionsRequest;
import com.example.webhook.endpoint.entity.EndpointStatus;
import com.example.webhook.endpoint.entity.EndpointSubscription;
import com.example.webhook.endpoint.entity.WebhookEndpoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EndpointServiceTest {

    @Mock
    private EndpointRepository endpointRepository;

    @Mock
    private EndpointSubscriptionRepository subscriptionRepository;

    @Mock
    private DeliveryRepository deliveryRepository;

    private WebhookUrlValidator webhookUrlValidator;
    private EndpointService endpointService;

    @BeforeEach
    void setUp() {
        webhookUrlValidator = new WebhookUrlValidator("local");
        endpointService = new EndpointService(
                endpointRepository,
                subscriptionRepository,
                deliveryRepository,
                webhookUrlValidator
        );
    }

    @Test
    void createEndpointNormalizesUrlDefaultsRateLimitAndDeduplicatesSubscriptions() {
        UUID userId = UUID.randomUUID();
        when(endpointRepository.save(any(WebhookEndpoint.class))).thenAnswer(inv -> inv.getArgument(0));
        when(subscriptionRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        CreateEndpointRequest request = new CreateEndpointRequest(
                "  Orders Receiver  ",
                "  http://localhost:9000/hook  ",
                null,
                List.of("order.created", "order.created", " payment.failed ")
        );

        EndpointResponse response = endpointService.createEndpoint(userId, request);

        assertEquals("Orders Receiver", response.name());
        assertEquals("http://localhost:9000/hook", response.url());
        assertEquals(EndpointStatus.ACTIVE, response.status());
        assertEquals(10, response.rateLimitPerSecond());
        assertEquals(List.of("order.created", "payment.failed"), response.eventTypes());
    }

    @Test
    void listEndpointsBatchLoadsSubscriptions() {
        UUID userId = UUID.randomUUID();
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        WebhookEndpoint ep1 = new WebhookEndpoint(id1, userId, "One", "http://localhost:9001/1", 10);
        WebhookEndpoint ep2 = new WebhookEndpoint(id2, userId, "Two", "http://localhost:9002/2", 20);

        when(endpointRepository.findAllByUserIdAndStatusNotOrderByCreatedAtDesc(userId, EndpointStatus.DELETED))
                .thenReturn(List.of(ep1, ep2));
        when(subscriptionRepository.findAllByEndpointIdIn(List.of(id1, id2)))
                .thenReturn(List.of(new EndpointSubscription(UUID.randomUUID(), id1, "order.created")));

        List<EndpointResponse> result = endpointService.listEndpoints(userId);

        assertEquals(2, result.size());
        assertEquals(List.of("order.created"), result.get(0).eventTypes());
        assertTrue(result.get(1).eventTypes().isEmpty());
        verify(subscriptionRepository, never()).findAllByEndpointId(any());
    }

    @Test
    void getEndpointEnforcesOwnership() {
        UUID userId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        when(endpointRepository.findByIdAndUserIdAndStatusNot(endpointId, userId, EndpointStatus.DELETED))
                .thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> endpointService.getEndpoint(userId, endpointId));
    }

    @Test
    void updateEndpointRejectsDeletedStatus() {
        UUID userId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        UpdateEndpointRequest request = new UpdateEndpointRequest(
                "Updated",
                "http://localhost:9000/hook",
                EndpointStatus.DELETED,
                15
        );

        assertThrows(IllegalArgumentException.class,
                () -> endpointService.updateEndpoint(userId, endpointId, request));
        verifyNoInteractions(endpointRepository);
    }

    @Test
    void deleteEndpointSoftDeletesOwnedEndpoint() {
        UUID userId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        WebhookEndpoint endpoint = new WebhookEndpoint(endpointId, userId, "Orders", "http://localhost:9000/hook", 10);

        when(endpointRepository.findByIdAndUserIdAndStatusNot(endpointId, userId, EndpointStatus.DELETED))
                .thenReturn(Optional.of(endpoint));

        endpointService.deleteEndpoint(userId, endpointId);

        ArgumentCaptor<WebhookEndpoint> captor = ArgumentCaptor.forClass(WebhookEndpoint.class);
        verify(endpointRepository).save(captor.capture());
        assertEquals(EndpointStatus.DELETED, captor.getValue().getStatus());
        assertNotNull(captor.getValue().getDeletedAt());
    }

    @Test
    void updateSubscriptionsReplacesExistingOnes() {
        UUID userId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        WebhookEndpoint endpoint = new WebhookEndpoint(endpointId, userId, "Orders", "http://localhost:9000/hook", 10);

        when(endpointRepository.findByIdAndUserIdAndStatusNot(endpointId, userId, EndpointStatus.DELETED))
                .thenReturn(Optional.of(endpoint));
        when(subscriptionRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        EndpointResponse response = endpointService.updateSubscriptions(
                userId,
                endpointId,
                new UpdateSubscriptionsRequest(List.of("order.paid", "order.paid"))
        );

        verify(subscriptionRepository).deleteAllByEndpointId(endpointId);
        verify(subscriptionRepository).flush();
        assertEquals(List.of("order.paid"), response.eventTypes());
    }

    @Test
    void getEndpointStatsChecksOwnership() {
        UUID userId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        WebhookEndpoint endpoint = new WebhookEndpoint(endpointId, userId, "Orders", "http://localhost:9000/hook", 10);

        when(endpointRepository.findByIdAndUserIdAndStatusNot(endpointId, userId, EndpointStatus.DELETED))
                .thenReturn(Optional.of(endpoint));

        EndpointStatsResponse stats = endpointService.getEndpointStats(userId, endpointId);
        assertEquals(endpointId, stats.endpointId());
        assertEquals(0L, stats.totalDeliveries());
    }
}
