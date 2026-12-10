package com.example.webhook.endpoint.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateEndpointRequest(
        @NotBlank(message = "Endpoint name is required")
        @Size(max = 120, message = "Endpoint name must not exceed 120 characters")
        String name,

        @NotBlank(message = "Endpoint URL is required")
        @Size(max = 2048, message = "Endpoint URL must not exceed 2048 characters")
        String url,

        @Min(value = 1, message = "Rate limit must be at least 1 request per second")
        @Max(value = 1000, message = "Rate limit must not exceed 1000 requests per second")
        Integer rateLimitPerSecond,

        List<@NotBlank(message = "Event type must not be blank") @Size(max = 120) String> eventTypes
) {
}
