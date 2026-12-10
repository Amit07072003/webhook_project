package com.example.webhook.event;

import com.example.webhook.event.entity.Event;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface EventRepository extends JpaRepository<Event, UUID> {

    Optional<Event> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);

    Optional<Event> findByIdAndUserId(UUID id, UUID userId);

    Page<Event> findAllByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    long countByUserId(UUID userId);
}
