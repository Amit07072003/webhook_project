package com.example.webhook.endpoint.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "endpoint_subscriptions")
public class EndpointSubscription {

    @Id
    private UUID id;

    @Column(name = "endpoint_id", nullable = false)
    private UUID endpointId;

    @Column(name = "event_type", nullable = false, length = 120)
    private String eventType;

    protected EndpointSubscription() {
    }

    public EndpointSubscription(UUID id, UUID endpointId, String eventType) {
        this.id = id;
        this.endpointId = endpointId;
        this.eventType = eventType;
    }

    public UUID getId() {
        return id;
    }

    public UUID getEndpointId() {
        return endpointId;
    }

    public String getEventType() {
        return eventType;
    }
}
