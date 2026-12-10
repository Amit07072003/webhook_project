package com.example.webhook.analytics.dto;

import com.example.webhook.delivery.dto.DeliveryResponse;

import java.util.List;

public record AnalyticsOverviewResponse(
        long totalEvents,
        long totalDeliveries,
        long successfulDeliveries,
        long failedDeliveries,
        long deadLetterDeliveries,
        long pendingDeliveries,
        Double averageResponseTimeMs,
        List<DeliveryResponse> recentFailures
) {
}
