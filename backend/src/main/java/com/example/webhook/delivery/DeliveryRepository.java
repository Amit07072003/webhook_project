package com.example.webhook.delivery;

import com.example.webhook.delivery.entity.Delivery;
import com.example.webhook.delivery.entity.DeliveryStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeliveryRepository extends JpaRepository<Delivery, UUID>, DeliveryRepositoryCustom {

    long countByEventId(UUID eventId);

    @Query("""
            SELECT d.eventId AS eventId, COUNT(d) AS deliveryCount
            FROM Delivery d
            WHERE d.eventId IN :eventIds
            GROUP BY d.eventId
            """)
    List<EventDeliveryCount> countByEventIdIn(@Param("eventIds") Collection<UUID> eventIds);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE deliveries
            SET status = 'PROCESSING',
                locked_by = :workerId,
                locked_until = :lockedUntil,
                claim_token = :claimToken,
                attempt_count = attempt_count + 1,
                updated_at = :now
            WHERE id = :deliveryId
              AND (
                  (status IN ('PENDING', 'RETRY_SCHEDULED') AND next_attempt_at <= :now)
                  OR (status = 'PROCESSING' AND locked_until IS NOT NULL AND locked_until < :now)
              )
            """, nativeQuery = true)
    int claimDelivery(
            @Param("deliveryId") UUID deliveryId,
            @Param("workerId") String workerId,
            @Param("lockedUntil") Instant lockedUntil,
            @Param("claimToken") UUID claimToken,
            @Param("now") Instant now
    );

    Optional<Delivery> findByIdAndClaimToken(UUID id, UUID claimToken);

    @Query("""
            SELECT d FROM Delivery d
            JOIN Event e ON e.id = d.eventId
            WHERE d.id = :deliveryId
              AND e.userId = :userId
            """)
    Optional<Delivery> findByIdAndUserId(
            @Param("deliveryId") UUID deliveryId,
            @Param("userId") UUID userId
    );

    @Query("""
            SELECT
                COUNT(d) AS totalDeliveries,
                COALESCE(SUM(CASE WHEN d.status = com.example.webhook.delivery.entity.DeliveryStatus.SUCCESS THEN 1 ELSE 0 END), 0) AS successfulDeliveries,
                COALESCE(SUM(CASE WHEN d.status = com.example.webhook.delivery.entity.DeliveryStatus.FAILED THEN 1 ELSE 0 END), 0) AS failedDeliveries,
                COALESCE(SUM(CASE WHEN d.status = com.example.webhook.delivery.entity.DeliveryStatus.DEAD_LETTER THEN 1 ELSE 0 END), 0) AS deadLetterDeliveries,
                COALESCE(SUM(CASE WHEN d.status IN (
                    com.example.webhook.delivery.entity.DeliveryStatus.PENDING,
                    com.example.webhook.delivery.entity.DeliveryStatus.PROCESSING,
                    com.example.webhook.delivery.entity.DeliveryStatus.RETRY_SCHEDULED
                ) THEN 1 ELSE 0 END), 0) AS pendingDeliveries,
                AVG(d.responseTimeMs) AS averageResponseTimeMs
            FROM Delivery d
            JOIN Event e ON e.id = d.eventId
            WHERE e.userId = :userId
            """)
    DeliveryAggregateStats aggregateUserStats(@Param("userId") UUID userId);

    @Query("""
            SELECT
                d.endpointId AS endpointId,
                COUNT(d) AS totalDeliveries,
                COALESCE(SUM(CASE WHEN d.status = com.example.webhook.delivery.entity.DeliveryStatus.SUCCESS THEN 1 ELSE 0 END), 0) AS successfulDeliveries,
                COALESCE(SUM(CASE WHEN d.status = com.example.webhook.delivery.entity.DeliveryStatus.FAILED THEN 1 ELSE 0 END), 0) AS failedDeliveries,
                COALESCE(SUM(CASE WHEN d.status = com.example.webhook.delivery.entity.DeliveryStatus.DEAD_LETTER THEN 1 ELSE 0 END), 0) AS deadLetterDeliveries,
                COALESCE(SUM(CASE WHEN d.status IN (
                    com.example.webhook.delivery.entity.DeliveryStatus.PENDING,
                    com.example.webhook.delivery.entity.DeliveryStatus.PROCESSING,
                    com.example.webhook.delivery.entity.DeliveryStatus.RETRY_SCHEDULED
                ) THEN 1 ELSE 0 END), 0) AS pendingDeliveries,
                AVG(d.responseTimeMs) AS averageResponseTimeMs
            FROM Delivery d
            JOIN Event e ON e.id = d.eventId
            WHERE e.userId = :userId
            GROUP BY d.endpointId
            """)
    List<EndpointDeliveryAggregate> aggregateAllEndpointStats(@Param("userId") UUID userId);

    @Query("""
            SELECT
                d.endpointId AS endpointId,
                COUNT(d) AS totalDeliveries,
                COALESCE(SUM(CASE WHEN d.status = com.example.webhook.delivery.entity.DeliveryStatus.SUCCESS THEN 1 ELSE 0 END), 0) AS successfulDeliveries,
                COALESCE(SUM(CASE WHEN d.status = com.example.webhook.delivery.entity.DeliveryStatus.FAILED THEN 1 ELSE 0 END), 0) AS failedDeliveries,
                COALESCE(SUM(CASE WHEN d.status = com.example.webhook.delivery.entity.DeliveryStatus.DEAD_LETTER THEN 1 ELSE 0 END), 0) AS deadLetterDeliveries,
                COALESCE(SUM(CASE WHEN d.status IN (
                    com.example.webhook.delivery.entity.DeliveryStatus.PENDING,
                    com.example.webhook.delivery.entity.DeliveryStatus.PROCESSING,
                    com.example.webhook.delivery.entity.DeliveryStatus.RETRY_SCHEDULED
                ) THEN 1 ELSE 0 END), 0) AS pendingDeliveries,
                AVG(d.responseTimeMs) AS averageResponseTimeMs
            FROM Delivery d
            JOIN Event e ON e.id = d.eventId
            WHERE e.userId = :userId
              AND d.endpointId = :endpointId
            GROUP BY d.endpointId
            """)
    List<EndpointDeliveryAggregate> aggregateSingleEndpointStats(
            @Param("userId") UUID userId,
            @Param("endpointId") UUID endpointId
    );

    @Query("""
            SELECT d FROM Delivery d
            JOIN Event e ON e.id = d.eventId
            WHERE e.userId = :userId
              AND d.status IN (
                  com.example.webhook.delivery.entity.DeliveryStatus.FAILED,
                  com.example.webhook.delivery.entity.DeliveryStatus.DEAD_LETTER,
                  com.example.webhook.delivery.entity.DeliveryStatus.RETRY_SCHEDULED
              )
            ORDER BY d.updatedAt DESC
            """)
    List<Delivery> findRecentFailures(@Param("userId") UUID userId, Pageable pageable);

    @Query("""
            SELECT d FROM Delivery d
            WHERE (d.status = com.example.webhook.delivery.entity.DeliveryStatus.RETRY_SCHEDULED AND d.nextAttemptAt <= :now)
               OR (d.status = com.example.webhook.delivery.entity.DeliveryStatus.PROCESSING
                   AND d.lockedUntil IS NOT NULL AND d.lockedUntil < :now)
               OR (d.status = com.example.webhook.delivery.entity.DeliveryStatus.PENDING AND d.createdAt < :stalePendingCutoff)
            ORDER BY d.nextAttemptAt ASC
            """)
    List<Delivery> findRecoverableDeliveries(
            @Param("now") Instant now,
            @Param("stalePendingCutoff") Instant stalePendingCutoff,
            Pageable pageable
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE deliveries
            SET status = 'PENDING',
                next_attempt_at = :now,
                locked_by = NULL,
                locked_until = NULL,
                claim_token = NULL,
                manual_retry_by = :userId,
                manual_retry_at = :now,
                updated_at = :now
            WHERE id = :deliveryId
              AND status IN ('DEAD_LETTER', 'FAILED')
            """, nativeQuery = true)
    int triggerManualRetry(
            @Param("deliveryId") UUID deliveryId,
            @Param("userId") UUID userId,
            @Param("now") Instant now
    );

    interface EventDeliveryCount {
        UUID getEventId();

        long getDeliveryCount();
    }

    interface DeliveryAggregateStats {
        long getTotalDeliveries();

        long getSuccessfulDeliveries();

        long getFailedDeliveries();

        long getDeadLetterDeliveries();

        long getPendingDeliveries();

        Double getAverageResponseTimeMs();
    }

    interface EndpointDeliveryAggregate extends DeliveryAggregateStats {
        UUID getEndpointId();
    }
}
