package com.example.webhook.outbox;

import com.example.webhook.outbox.entity.OutboxEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface OutboxRepository extends JpaRepository<OutboxEvent, UUID> {

    @Query("""
            SELECT o FROM OutboxEvent o
            WHERE o.publishedAt IS NULL
              AND o.availableAt <= :now
            ORDER BY o.availableAt ASC, o.createdAt ASC
            """)
    List<OutboxEvent> findDueUnpublished(@Param("now") Instant now, Pageable pageable);

    long countByPublishedAtIsNull();

    long countByPublishedAtIsNullAndCreatedAtBefore(Instant threshold);
}
