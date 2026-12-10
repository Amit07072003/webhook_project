package com.example.webhook.analytics.dto;

import com.example.webhook.endpoint.entity.EndpointStatus;

import java.util.UUID;

public record EndpointAnalyticsResponse(
        UUID endpointId,
        String endpointName,
        String url,
        EndpointStatus status,
        long totalDeliveries,
        long successfulDeliveries,
        long failedDeliveries,
        long deadLetterDeliveries,
        long pendingDeliveries,
        double successRatePercent,
        Double averageResponseTimeMs
) {
}
