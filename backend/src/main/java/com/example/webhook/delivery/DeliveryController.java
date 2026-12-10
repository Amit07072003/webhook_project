package com.example.webhook.delivery;

import com.example.webhook.auth.AuthenticatedUser;
import com.example.webhook.common.response.PageResponse;
import com.example.webhook.delivery.dto.DeliveryDetailResponse;
import com.example.webhook.delivery.dto.DeliveryResponse;
import com.example.webhook.delivery.entity.DeliveryStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/deliveries")
public class DeliveryController {

    private final DeliveryService deliveryService;

    public DeliveryController(DeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    @GetMapping
    public PageResponse<DeliveryResponse> listDeliveries(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(required = false) DeliveryStatus status,
            @RequestParam(required = false) UUID endpointId,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return deliveryService.listDeliveries(
                currentUser.userId(),
                status,
                endpointId,
                eventType,
                from,
                to,
                page,
                size
        );
    }

    @GetMapping("/dead-letter")
    public PageResponse<DeliveryResponse> listDeadLetterDeliveries(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return deliveryService.listDeadLetterDeliveries(currentUser.userId(), page, size);
    }

    @GetMapping("/{id}")
    public DeliveryDetailResponse getDeliveryDetail(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable UUID id
    ) {
        return deliveryService.getDeliveryDetail(currentUser.userId(), id);
    }

    @PostMapping("/{id}/retry")
    public DeliveryResponse manualRetry(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @PathVariable UUID id
    ) {
        return deliveryService.manualRetry(currentUser.userId(), id);
    }
}
