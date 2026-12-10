package com.example.webhook.delivery.entity;

public enum DeliveryStatus {
    PENDING,
    PROCESSING,
    RETRY_SCHEDULED,
    SUCCESS,
    FAILED,
    DEAD_LETTER,
    CANCELLED
}
