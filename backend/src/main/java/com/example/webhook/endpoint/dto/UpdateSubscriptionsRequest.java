package com.example.webhook.endpoint.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public record UpdateSubscriptionsRequest(
        @NotNull(message = "Event types list is required")
        List<@NotBlank(message = "Event type must not be blank") @Size(max = 120) String> eventTypes
) {
}
