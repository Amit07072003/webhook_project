package com.example.webhook.endpoint.entity;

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
@Table(name = "webhook_endpoints")
public class WebhookEndpoint {

    @Id
    private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 2048)
    private String url;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private EndpointStatus status;

    @Column(name = "signing_secret_encrypted", length = 512)
    private String signingSecretEncrypted;

    @Column(name = "rate_limit_per_second", nullable = false)
    private int rateLimitPerSecond;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected WebhookEndpoint() {
    }

    public WebhookEndpoint(UUID id, UUID userId, String name, String url, int rateLimitPerSecond) {
        this.id = id;
        this.userId = userId;
        this.name = name;
        this.url = url;
        this.status = EndpointStatus.ACTIVE;
        this.rateLimitPerSecond = rateLimitPerSecond;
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

    public void updateConfiguration(String name, String url, EndpointStatus status, int rateLimitPerSecond) {
        this.name = name;
        this.url = url;
        this.status = status;
        this.rateLimitPerSecond = rateLimitPerSecond;
    }

    public void markDeleted() {
        this.status = EndpointStatus.DELETED;
        this.deletedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getName() {
        return name;
    }

    public String getUrl() {
        return url;
    }

    public EndpointStatus getStatus() {
        return status;
    }

    public int getRateLimitPerSecond() {
        return rateLimitPerSecond;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Instant getDeletedAt() {
        return deletedAt;
    }
}
