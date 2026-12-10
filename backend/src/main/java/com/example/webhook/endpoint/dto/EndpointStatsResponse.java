package com.example.webhook.endpoint.dto;

import java.util.UUID;

public record EndpointStatsResponse(
        UUID endpointId,
        long totalDeliveries,
        long successfulDeliveries,
        long failedDeliveries,
        long deadLetterDeliveries,
        long pendingDeliveries,
        double successRatePercent,
        Double averageResponseTimeMs
) {
}
