package com.example.webhook.endpoint.dto;

import com.example.webhook.endpoint.entity.EndpointStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record EndpointResponse(
        UUID id,
        String name,
        String url,
        EndpointStatus status,
        int rateLimitPerSecond,
        List<String> eventTypes,
        Instant createdAt,
        Instant updatedAt
) {
}
