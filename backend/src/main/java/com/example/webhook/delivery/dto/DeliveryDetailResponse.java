package com.example.webhook.delivery.dto;

import java.util.List;

public record DeliveryDetailResponse(
        DeliveryResponse delivery,
        List<DeliveryAttemptResponse> attempts
) {
}
