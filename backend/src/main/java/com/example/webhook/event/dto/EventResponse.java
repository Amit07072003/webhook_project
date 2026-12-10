package com.example.webhook.event.dto;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record EventResponse(
        UUID id,
        String eventType,
        String source,
        JsonNode payload,
        String idempotencyKey,
        long deliveryCount,
        boolean deduplicated,
        Instant createdAt
) {
}
