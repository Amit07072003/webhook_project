package com.example.webhook.event.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateEventRequest(
        @JsonAlias("event_type")
        @NotBlank(message = "Event type is required")
        @Size(max = 120, message = "Event type must not exceed 120 characters")
        String eventType,

        @NotBlank(message = "Source is required")
        @Size(max = 120, message = "Source must not exceed 120 characters")
        String source,

        @NotNull(message = "Payload is required")
        JsonNode payload
) {
}
