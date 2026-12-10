package com.example.webhook.delivery;

import com.example.webhook.auth.JwtAuthenticationFilter;
import com.example.webhook.auth.JwtService;
import com.example.webhook.common.exception.GlobalExceptionHandler;
import com.example.webhook.common.exception.ResourceNotFoundException;
import com.example.webhook.common.response.PageResponse;
import com.example.webhook.config.SecurityConfig;
import com.example.webhook.delivery.dto.DeliveryAttemptResponse;
import com.example.webhook.delivery.dto.DeliveryDetailResponse;
import com.example.webhook.delivery.dto.DeliveryResponse;
import com.example.webhook.delivery.entity.DeliveryStatus;
import com.example.webhook.delivery.entity.TriggerType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(DeliveryController.class)
@Import({SecurityConfig.class, JwtService.class, JwtAuthenticationFilter.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.jwt.secret=test-only-jwt-secret-key-at-least-32-bytes-long",
        "app.jwt.expiration-ms=60000"
})
class DeliveryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private DeliveryService deliveryService;

    @Test
    void deliveriesRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/deliveries"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication is required"));
    }

    @Test
    void listAndGetDeliveryDetailWorkWithJwt() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID deliveryId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");

        DeliveryResponse delivery = new DeliveryResponse(
                deliveryId,
                eventId,
                "order.created",
                endpointId,
                "http://localhost:9000/hook",
                DeliveryStatus.SUCCESS,
                1,
                Instant.now(),
                200,
                null,
                35L,
                Instant.now(),
                Instant.now()
        );
        DeliveryAttemptResponse attempt = new DeliveryAttemptResponse(
                UUID.randomUUID(), 1, 200, 35L, null, null, Instant.now(), Instant.now(), TriggerType.AUTOMATIC
        );

        when(deliveryService.listDeliveries(userId, DeliveryStatus.SUCCESS, null, null, null, null, 0, 20))
                .thenReturn(new PageResponse<>(List.of(delivery), 0, 20, 1, 1));
        when(deliveryService.getDeliveryDetail(userId, deliveryId))
                .thenReturn(new DeliveryDetailResponse(delivery, List.of(attempt)));

        mockMvc.perform(get("/api/v1/deliveries")
                        .param("status", "SUCCESS")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(deliveryId.toString()))
                .andExpect(jsonPath("$.items[0].status").value("SUCCESS"));

        mockMvc.perform(get("/api/v1/deliveries/{id}", deliveryId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delivery.id").value(deliveryId.toString()))
                .andExpect(jsonPath("$.attempts[0].attemptNumber").value(1));
    }

    @Test
    void getDeliveryReturnsNotFoundWhenNotOwned() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID deliveryId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");

        when(deliveryService.getDeliveryDetail(userId, deliveryId))
                .thenThrow(new ResourceNotFoundException("Delivery not found"));

        mockMvc.perform(get("/api/v1/deliveries/{id}", deliveryId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Delivery not found"));
    }

    @Test
    void deadLetterAndManualRetryEndpointsWorkWithJwt() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID deliveryId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");

        DeliveryResponse dlqItem = new DeliveryResponse(
                deliveryId,
                UUID.randomUUID(),
                "order.created",
                UUID.randomUUID(),
                "http://localhost:9000/hook",
                DeliveryStatus.DEAD_LETTER,
                5,
                Instant.now(),
                500,
                "HTTP 500",
                120L,
                Instant.now(),
                Instant.now()
        );
        DeliveryResponse retried = new DeliveryResponse(
                deliveryId,
                dlqItem.eventId(),
                "order.created",
                dlqItem.endpointId(),
                "http://localhost:9000/hook",
                DeliveryStatus.PENDING,
                5,
                Instant.now(),
                500,
                "HTTP 500",
                120L,
                Instant.now(),
                Instant.now()
        );

        when(deliveryService.listDeadLetterDeliveries(userId, 0, 20))
                .thenReturn(new PageResponse<>(List.of(dlqItem), 0, 20, 1, 1));
        when(deliveryService.manualRetry(userId, deliveryId)).thenReturn(retried);

        mockMvc.perform(get("/api/v1/deliveries/dead-letter")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("DEAD_LETTER"));

        mockMvc.perform(post("/api/v1/deliveries/{id}/retry", deliveryId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
    }
}
