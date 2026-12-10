package com.example.webhook.delivery;

import com.example.webhook.delivery.entity.Delivery;
import com.example.webhook.delivery.entity.DeliveryStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.UUID;

public interface DeliveryRepositoryCustom {

    Page<Delivery> findUserDeliveries(
            UUID userId,
            DeliveryStatus status,
            UUID endpointId,
            String eventType,
            Instant from,
            Instant to,
            Pageable pageable
    );
}
