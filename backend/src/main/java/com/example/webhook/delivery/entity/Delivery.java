package com.example.webhook.delivery.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "deliveries")
public class Delivery {

    @Id
    private UUID id;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "endpoint_id", nullable = false)
    private UUID endpointId;

    @Column(name = "endpoint_url_snapshot", nullable = false, length = 2048)
    private String endpointUrlSnapshot;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private DeliveryStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "locked_by", length = 120)
    private String lockedBy;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "claim_token")
    private UUID claimToken;

    @Column(name = "last_http_status")
    private Integer lastHttpStatus;

    @Column(name = "last_error", length = 1000)
    private String lastError;

    @Column(name = "response_time_ms")
    private Long responseTimeMs;

    @Column(name = "manual_retry_by")
    private UUID manualRetryBy;

    @Column(name = "manual_retry_at")
    private Instant manualRetryAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Delivery() {
    }

    public Delivery(
            UUID id,
            UUID eventId,
            UUID endpointId,
            String endpointUrlSnapshot,
            Instant nextAttemptAt
    ) {
        this.id = id;
        this.eventId = eventId;
        this.endpointId = endpointId;
        this.endpointUrlSnapshot = endpointUrlSnapshot;
        this.status = DeliveryStatus.PENDING;
        this.attemptCount = 0;
        this.nextAttemptAt = nextAttemptAt;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getEventId() {
        return eventId;
    }

    public UUID getEndpointId() {
        return endpointId;
    }

    public String getEndpointUrlSnapshot() {
        return endpointUrlSnapshot;
    }

    public DeliveryStatus getStatus() {
        return status;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public Instant getNextAttemptAt() {
        return nextAttemptAt;
    }

    public String getLockedBy() {
        return lockedBy;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public UUID getClaimToken() {
        return claimToken;
    }

    public Integer getLastHttpStatus() {
        return lastHttpStatus;
    }

    public String getLastError() {
        return lastError;
    }

    public Long getResponseTimeMs() {
        return responseTimeMs;
    }

    public UUID getManualRetryBy() {
        return manualRetryBy;
    }

    public Instant getManualRetryAt() {
        return manualRetryAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void markSuccess(int httpStatus, long responseTimeMs) {
        this.status = DeliveryStatus.SUCCESS;
        this.lastHttpStatus = httpStatus;
        this.lastError = null;
        this.responseTimeMs = responseTimeMs;
        clearLease();
    }

    public void scheduleRetry(Integer httpStatus, long responseTimeMs, String error, Instant nextAttemptAt) {
        this.status = DeliveryStatus.RETRY_SCHEDULED;
        this.lastHttpStatus = httpStatus;
        this.lastError = error;
        this.responseTimeMs = responseTimeMs;
        this.nextAttemptAt = nextAttemptAt;
        clearLease();
    }

    public void markDeadLetter(Integer httpStatus, long responseTimeMs, String error) {
        this.status = DeliveryStatus.DEAD_LETTER;
        this.lastHttpStatus = httpStatus;
        this.lastError = error;
        this.responseTimeMs = responseTimeMs;
        clearLease();
    }

    public void markFailed(Integer httpStatus, long responseTimeMs, String error) {
        this.status = DeliveryStatus.FAILED;
        this.lastHttpStatus = httpStatus;
        this.lastError = error;
        this.responseTimeMs = responseTimeMs;
        clearLease();
    }

    public void markCancelled(String reason) {
        this.status = DeliveryStatus.CANCELLED;
        this.lastError = reason;
        clearLease();
    }

    public void rescheduleThrottled(Instant nextAttemptAt) {
        this.attemptCount = Math.max(0, this.attemptCount - 1);
        this.status = DeliveryStatus.RETRY_SCHEDULED;
        this.nextAttemptAt = nextAttemptAt;
        clearLease();
    }

    private void clearLease() {
        this.lockedBy = null;
        this.lockedUntil = null;
        this.claimToken = null;
    }
}
