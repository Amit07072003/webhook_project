package com.example.webhook.delivery.dto;

import com.example.webhook.delivery.entity.TriggerType;

import java.time.Instant;
import java.util.UUID;

public record DeliveryAttemptResponse(
        UUID id,
        int attemptNumber,
        Integer httpStatus,
        Long responseTimeMs,
        String errorType,
        String errorMessage,
        Instant startedAt,
        Instant finishedAt,
        TriggerType triggerType
) {
}
