package com.example.webhook.endpoint.dto;

import com.example.webhook.endpoint.entity.EndpointStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateEndpointRequest(
        @NotBlank(message = "Endpoint name is required")
        @Size(max = 120, message = "Endpoint name must not exceed 120 characters")
        String name,

        @NotBlank(message = "Endpoint URL is required")
        @Size(max = 2048, message = "Endpoint URL must not exceed 2048 characters")
        String url,

        @NotNull(message = "Endpoint status is required")
        EndpointStatus status,

        @NotNull(message = "Rate limit is required")
        @Min(value = 1, message = "Rate limit must be at least 1 request per second")
        @Max(value = 1000, message = "Rate limit must not exceed 1000 requests per second")
        Integer rateLimitPerSecond
) {
}
