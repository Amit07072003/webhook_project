package com.example.webhook.endpoint;

import com.example.webhook.common.exception.ResourceNotFoundException;
import com.example.webhook.common.validation.WebhookUrlValidator;
import com.example.webhook.delivery.DeliveryRepository;
import com.example.webhook.delivery.DeliveryRepository.EndpointDeliveryAggregate;
import com.example.webhook.endpoint.dto.CreateEndpointRequest;
import com.example.webhook.endpoint.dto.EndpointResponse;
import com.example.webhook.endpoint.dto.EndpointStatsResponse;
import com.example.webhook.endpoint.dto.UpdateEndpointRequest;
import com.example.webhook.endpoint.dto.UpdateSubscriptionsRequest;
import com.example.webhook.endpoint.entity.EndpointStatus;
import com.example.webhook.endpoint.entity.EndpointSubscription;
import com.example.webhook.endpoint.entity.WebhookEndpoint;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Manages user-owned webhook endpoints and their subscribed event types.
 * All queries enforce userId ownership and exclude soft-deleted endpoints.
 */
@Service
public class EndpointService {

    private static final int DEFAULT_RATE_LIMIT_PER_SECOND = 10;

    private final EndpointRepository endpointRepository;
    private final EndpointSubscriptionRepository subscriptionRepository;
    private final DeliveryRepository deliveryRepository;
    private final WebhookUrlValidator webhookUrlValidator;

    public EndpointService(
            EndpointRepository endpointRepository,
            EndpointSubscriptionRepository subscriptionRepository,
            DeliveryRepository deliveryRepository,
            WebhookUrlValidator webhookUrlValidator
    ) {
        this.endpointRepository = endpointRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.deliveryRepository = deliveryRepository;
        this.webhookUrlValidator = webhookUrlValidator;
    }

    @Transactional
    public EndpointResponse createEndpoint(UUID userId, CreateEndpointRequest request) {
        String normalizedUrl = webhookUrlValidator.validateAndNormalize(request.url());
        int rateLimit = request.rateLimitPerSecond() != null
                ? request.rateLimitPerSecond()
                : DEFAULT_RATE_LIMIT_PER_SECOND;

        WebhookEndpoint endpoint = new WebhookEndpoint(
                UUID.randomUUID(),
                userId,
                request.name().trim(),
                normalizedUrl,
                rateLimit
        );
        WebhookEndpoint saved = endpointRepository.save(endpoint);

        List<String> eventTypes = saveSubscriptions(saved.getId(), request.eventTypes());
        return toResponse(saved, eventTypes);
    }

    @Transactional(readOnly = true)
    public List<EndpointResponse> listEndpoints(UUID userId) {
        List<WebhookEndpoint> endpoints = endpointRepository
                .findAllByUserIdAndStatusNotOrderByCreatedAtDesc(userId, EndpointStatus.DELETED);

        if (endpoints.isEmpty()) {
            return List.of();
        }

        // Batch-load all subscriptions in one query to avoid N+1 lookups per endpoint.
        List<UUID> endpointIds = endpoints.stream()
                .map(WebhookEndpoint::getId)
                .toList();
        Map<UUID, List<String>> subscriptionsByEndpoint = subscriptionRepository
                .findAllByEndpointIdIn(endpointIds)
                .stream()
                .collect(Collectors.groupingBy(
                        EndpointSubscription::getEndpointId,
                        Collectors.mapping(EndpointSubscription::getEventType, Collectors.toList())
                ));

        return endpoints.stream()
                .map(endpoint -> toResponse(
                        endpoint,
                        subscriptionsByEndpoint.getOrDefault(endpoint.getId(), List.of())
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public EndpointResponse getEndpoint(UUID userId, UUID endpointId) {
        WebhookEndpoint endpoint = findOwnedEndpoint(userId, endpointId);
        List<String> eventTypes = loadEventTypes(endpointId);
        return toResponse(endpoint, eventTypes);
    }

    @Transactional
    public EndpointResponse updateEndpoint(UUID userId, UUID endpointId, UpdateEndpointRequest request) {
        if (request.status() == EndpointStatus.DELETED) {
            throw new IllegalArgumentException("Use DELETE to deactivate an endpoint");
        }

        WebhookEndpoint endpoint = findOwnedEndpoint(userId, endpointId);
        String normalizedUrl = webhookUrlValidator.validateAndNormalize(request.url());

        endpoint.updateConfiguration(
                request.name().trim(),
                normalizedUrl,
                request.status(),
                request.rateLimitPerSecond()
        );
        WebhookEndpoint saved = endpointRepository.save(endpoint);
        List<String> eventTypes = loadEventTypes(endpointId);
        return toResponse(saved, eventTypes);
    }

    @Transactional
    public void deleteEndpoint(UUID userId, UUID endpointId) {
        WebhookEndpoint endpoint = findOwnedEndpoint(userId, endpointId);
        // Soft-delete so historical delivery and attempt records remain intact.
        endpoint.markDeleted();
        endpointRepository.save(endpoint);
    }

    @Transactional
    public EndpointResponse updateSubscriptions(
            UUID userId,
            UUID endpointId,
            UpdateSubscriptionsRequest request
    ) {
        WebhookEndpoint endpoint = findOwnedEndpoint(userId, endpointId);

        // Flush deletes before inserting so the unique (endpoint_id, event_type) constraint is respected.
        subscriptionRepository.deleteAllByEndpointId(endpointId);
        subscriptionRepository.flush();

        List<String> eventTypes = saveSubscriptions(endpointId, request.eventTypes());
        return toResponse(endpoint, eventTypes);
    }

    @Transactional(readOnly = true)
    public EndpointStatsResponse getEndpointStats(UUID userId, UUID endpointId) {
        findOwnedEndpoint(userId, endpointId);
        List<EndpointDeliveryAggregate> rows = deliveryRepository.aggregateSingleEndpointStats(userId, endpointId);
        if (rows.isEmpty()) {
            return new EndpointStatsResponse(endpointId, 0L, 0L, 0L, 0L, 0L, 0.0, null);
        }
        EndpointDeliveryAggregate stats = rows.get(0);
        long total = stats.getTotalDeliveries();
        long successful = stats.getSuccessfulDeliveries();
        double successRate = total > 0 ? Math.round((successful * 10000.0) / total) / 100.0 : 0.0;
        return new EndpointStatsResponse(
                endpointId,
                total,
                successful,
                stats.getFailedDeliveries(),
                stats.getDeadLetterDeliveries(),
                stats.getPendingDeliveries(),
                successRate,
                stats.getAverageResponseTimeMs()
        );
    }

    private WebhookEndpoint findOwnedEndpoint(UUID userId, UUID endpointId) {
        return endpointRepository.findByIdAndUserIdAndStatusNot(endpointId, userId, EndpointStatus.DELETED)
                .orElseThrow(() -> new ResourceNotFoundException("Webhook endpoint not found"));
    }

    private List<String> loadEventTypes(UUID endpointId) {
        return subscriptionRepository.findAllByEndpointId(endpointId).stream()
                .map(EndpointSubscription::getEventType)
                .toList();
    }

    private List<String> saveSubscriptions(UUID endpointId, List<String> rawEventTypes) {
        if (rawEventTypes == null || rawEventTypes.isEmpty()) {
            return Collections.emptyList();
        }

        Set<String> uniqueEventTypes = new LinkedHashSet<>();
        for (String eventType : rawEventTypes) {
            if (eventType != null && !eventType.isBlank()) {
                uniqueEventTypes.add(eventType.trim());
            }
        }

        List<EndpointSubscription> entities = uniqueEventTypes.stream()
                .map(eventType -> new EndpointSubscription(UUID.randomUUID(), endpointId, eventType))
                .toList();
        subscriptionRepository.saveAll(entities);
        return List.copyOf(uniqueEventTypes);
    }

    private EndpointResponse toResponse(WebhookEndpoint endpoint, List<String> eventTypes) {
        return new EndpointResponse(
                endpoint.getId(),
                endpoint.getName(),
                endpoint.getUrl(),
                endpoint.getStatus(),
                endpoint.getRateLimitPerSecond(),
                eventTypes,
                endpoint.getCreatedAt(),
                endpoint.getUpdatedAt()
        );
    }
}
