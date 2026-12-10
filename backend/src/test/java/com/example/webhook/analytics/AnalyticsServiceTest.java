package com.example.webhook.analytics;

import com.example.webhook.analytics.dto.AnalyticsOverviewResponse;
import com.example.webhook.analytics.dto.EndpointAnalyticsResponse;
import com.example.webhook.delivery.DeliveryRepository;
import com.example.webhook.delivery.DeliveryRepository.DeliveryAggregateStats;
import com.example.webhook.delivery.DeliveryRepository.EndpointDeliveryAggregate;
import com.example.webhook.endpoint.EndpointRepository;
import com.example.webhook.endpoint.entity.EndpointStatus;
import com.example.webhook.endpoint.entity.WebhookEndpoint;
import com.example.webhook.event.EventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalyticsServiceTest {

    @Mock
    private EventRepository eventRepository;

    @Mock
    private DeliveryRepository deliveryRepository;

    @Mock
    private EndpointRepository endpointRepository;

    private AnalyticsService analyticsService;

    @BeforeEach
    void setUp() {
        analyticsService = new AnalyticsService(eventRepository, deliveryRepository, endpointRepository);
    }

    @Test
    void getOverviewAggregatesPersistedStats() {
        UUID userId = UUID.randomUUID();
        when(eventRepository.countByUserId(userId)).thenReturn(12L);
        when(deliveryRepository.aggregateUserStats(userId)).thenReturn(new DeliveryAggregateStats() {
            @Override
            public long getTotalDeliveries() { return 20L; }
            @Override
            public long getSuccessfulDeliveries() { return 15L; }
            @Override
            public long getFailedDeliveries() { return 2L; }
            @Override
            public long getDeadLetterDeliveries() { return 1L; }
            @Override
            public long getPendingDeliveries() { return 2L; }
            @Override
            public Double getAverageResponseTimeMs() { return 84.5; }
        });
        when(deliveryRepository.findRecentFailures(eq(userId), any())).thenReturn(List.of());

        AnalyticsOverviewResponse overview = analyticsService.getOverview(userId);

        assertEquals(12L, overview.totalEvents());
        assertEquals(20L, overview.totalDeliveries());
        assertEquals(15L, overview.successfulDeliveries());
        assertEquals(84.5, overview.averageResponseTimeMs());
    }

    @Test
    void getEndpointAnalyticsComputesSuccessRatePerEndpoint() {
        UUID userId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        WebhookEndpoint endpoint = new WebhookEndpoint(endpointId, userId, "Orders", "http://localhost:9000", 10);

        when(endpointRepository.findAllByUserIdAndStatusNotOrderByCreatedAtDesc(userId, EndpointStatus.DELETED))
                .thenReturn(List.of(endpoint));
        when(deliveryRepository.aggregateAllEndpointStats(userId))
                .thenReturn(List.of(new EndpointDeliveryAggregate() {
                    @Override
                    public UUID getEndpointId() { return endpointId; }
                    @Override
                    public long getTotalDeliveries() { return 4L; }
                    @Override
                    public long getSuccessfulDeliveries() { return 3L; }
                    @Override
                    public long getFailedDeliveries() { return 1L; }
                    @Override
                    public long getDeadLetterDeliveries() { return 0L; }
                    @Override
                    public long getPendingDeliveries() { return 0L; }
                    @Override
                    public Double getAverageResponseTimeMs() { return 55.0; }
                }));

        List<EndpointAnalyticsResponse> result = analyticsService.getEndpointAnalytics(userId);

        assertEquals(1, result.size());
        assertEquals(75.0, result.get(0).successRatePercent());
        assertEquals("Orders", result.get(0).endpointName());
    }
}
