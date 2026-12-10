package com.example.webhook.analytics;

import com.example.webhook.analytics.dto.AnalyticsOverviewResponse;
import com.example.webhook.analytics.dto.EndpointAnalyticsResponse;
import com.example.webhook.delivery.DeliveryRepository;
import com.example.webhook.delivery.DeliveryRepository.DeliveryAggregateStats;
import com.example.webhook.delivery.DeliveryRepository.EndpointDeliveryAggregate;
import com.example.webhook.delivery.dto.DeliveryResponse;
import com.example.webhook.delivery.entity.Delivery;
import com.example.webhook.endpoint.EndpointRepository;
import com.example.webhook.endpoint.entity.EndpointStatus;
import com.example.webhook.endpoint.entity.WebhookEndpoint;
import com.example.webhook.event.EventRepository;
import com.example.webhook.event.EventRepository.*;
import com.example.webhook.event.entity.Event;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Computes real persisted delivery and endpoint analytics scoped to the authenticated user.
 */
@Service
public class AnalyticsService {

    private static final int RECENT_FAILURE_LIMIT = 10;

    private final EventRepository eventRepository;
    private final DeliveryRepository deliveryRepository;
    private final EndpointRepository endpointRepository;

    public AnalyticsService(
            EventRepository eventRepository,
            DeliveryRepository deliveryRepository,
            EndpointRepository endpointRepository
    ) {
        this.eventRepository = eventRepository;
        this.deliveryRepository = deliveryRepository;
        this.endpointRepository = endpointRepository;
    }

    @Transactional(readOnly = true)
    public AnalyticsOverviewResponse getOverview(UUID userId) {
        long totalEvents = eventRepository.countByUserId(userId);
        DeliveryAggregateStats stats = deliveryRepository.aggregateUserStats(userId);

        List<Delivery> failures = deliveryRepository.findRecentFailures(
                userId,
                PageRequest.of(0, RECENT_FAILURE_LIMIT)
        );

        List<UUID> eventIds = failures.stream()
                .map(Delivery::getEventId)
                .distinct()
                .toList();
        Map<UUID, String> eventTypesById = eventIds.isEmpty()
                ? Map.of()
                : eventRepository.findAllById(eventIds).stream()
                        .collect(Collectors.toMap(Event::getId, Event::getEventType));

        List<DeliveryResponse> recentFailures = failures.stream()
                .map(d -> new DeliveryResponse(
                        d.getId(),
                        d.getEventId(),
                        eventTypesById.getOrDefault(d.getEventId(), ""),
                        d.getEndpointId(),
                        d.getEndpointUrlSnapshot(),
                        d.getStatus(),
                        d.getAttemptCount(),
                        d.getNextAttemptAt(),
                        d.getLastHttpStatus(),
                        d.getLastError(),
                        d.getResponseTimeMs(),
                        d.getCreatedAt(),
                        d.getUpdatedAt()
                ))
                .toList();

        return new AnalyticsOverviewResponse(
                totalEvents,
                stats != null ? stats.getTotalDeliveries() : 0L,
                stats != null ? stats.getSuccessfulDeliveries() : 0L,
                stats != null ? stats.getFailedDeliveries() : 0L,
                stats != null ? stats.getDeadLetterDeliveries() : 0L,
                stats != null ? stats.getPendingDeliveries() : 0L,
                stats != null ? stats.getAverageResponseTimeMs() : null,
                recentFailures
        );
    }

    @Transactional(readOnly = true)
    public List<EndpointAnalyticsResponse> getEndpointAnalytics(UUID userId) {
        List<WebhookEndpoint> endpoints = endpointRepository
                .findAllByUserIdAndStatusNotOrderByCreatedAtDesc(userId, EndpointStatus.DELETED);

        if (endpoints.isEmpty()) {
            return List.of();
        }

        Map<UUID, EndpointDeliveryAggregate> statsByEndpoint = deliveryRepository
                .aggregateAllEndpointStats(userId)
                .stream()
                .collect(Collectors.toMap(EndpointDeliveryAggregate::getEndpointId, a -> a));

        return endpoints.stream()
                .map(endpoint -> {
                    EndpointDeliveryAggregate agg = statsByEndpoint.get(endpoint.getId());
                    long total = agg != null ? agg.getTotalDeliveries() : 0L;
                    long successful = agg != null ? agg.getSuccessfulDeliveries() : 0L;
                    double successRate = total > 0 ? Math.round((successful * 10000.0) / total) / 100.0 : 0.0;
                    return new EndpointAnalyticsResponse(
                            endpoint.getId(),
                            endpoint.getName(),
                            endpoint.getUrl(),
                            endpoint.getStatus(),
                            total,
                            successful,
                            agg != null ? agg.getFailedDeliveries() : 0L,
                            agg != null ? agg.getDeadLetterDeliveries() : 0L,
                            agg != null ? agg.getPendingDeliveries() : 0L,
                            successRate,
                            agg != null ? agg.getAverageResponseTimeMs() : null
                    );
                })
                .toList();
    }
}
