package com.example.webhook.endpoint;

import com.example.webhook.endpoint.entity.EndpointStatus;
import com.example.webhook.endpoint.entity.WebhookEndpoint;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EndpointRepository extends JpaRepository<WebhookEndpoint, UUID> {

    List<WebhookEndpoint> findAllByUserIdAndStatusNotOrderByCreatedAtDesc(UUID userId, EndpointStatus excludedStatus);

    Optional<WebhookEndpoint> findByIdAndUserIdAndStatusNot(UUID id, UUID userId, EndpointStatus excludedStatus);

    @Query("""
            SELECT e FROM WebhookEndpoint e
            JOIN EndpointSubscription s ON s.endpointId = e.id
            WHERE e.userId = :userId
              AND e.status = com.example.webhook.endpoint.entity.EndpointStatus.ACTIVE
              AND s.eventType = :eventType
            """)
    List<WebhookEndpoint> findActiveByUserIdAndEventType(
            @Param("userId") UUID userId,
            @Param("eventType") String eventType
    );
}
