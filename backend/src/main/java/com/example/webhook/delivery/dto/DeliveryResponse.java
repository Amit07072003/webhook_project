package com.example.webhook.delivery.dto;

import com.example.webhook.delivery.entity.DeliveryStatus;

import java.time.Instant;
import java.util.UUID;

public record DeliveryResponse(
        UUID id,
        UUID eventId,
        String eventType,
        UUID endpointId,
        String endpointUrlSnapshot,
        DeliveryStatus status,
        int attemptCount,
        Instant nextAttemptAt,
        Integer lastHttpStatus,
        String lastError,
        Long responseTimeMs,
        Instant createdAt,
        Instant updatedAt
) {
}
