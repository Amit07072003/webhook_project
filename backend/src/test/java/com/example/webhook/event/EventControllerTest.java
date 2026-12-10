package com.example.webhook.event;

import com.example.webhook.auth.JwtAuthenticationFilter;
import com.example.webhook.auth.JwtService;
import com.example.webhook.common.exception.GlobalExceptionHandler;
import com.example.webhook.common.response.PageResponse;
import com.example.webhook.config.SecurityConfig;
import com.example.webhook.event.dto.EventResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EventController.class)
@Import({SecurityConfig.class, JwtService.class, JwtAuthenticationFilter.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.jwt.secret=test-only-jwt-secret-key-at-least-32-bytes-long",
        "app.jwt.expiration-ms=60000"
})
class EventControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private EventService eventService;

    @Test
    void eventsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/events"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication is required"));
    }

    @Test
    void ingestEventReturnsCreatedForNewEvent() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");
        ObjectNode payload = objectMapper.createObjectNode().put("order_id", "ORD1024");

        when(eventService.ingest(eq(userId), eq("order-ORD1024"), any()))
                .thenReturn(new EventResponse(
                        eventId,
                        "order.created",
                        "ecommerce",
                        payload,
                        "order-ORD1024",
                        2,
                        false,
                        Instant.now()
                ));

        mockMvc.perform(post("/api/v1/events")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "order-ORD1024")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "event_type": "order.created",
                                  "source": "ecommerce",
                                  "payload": { "order_id": "ORD1024" }
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(eventId.toString()))
                .andExpect(jsonPath("$.deduplicated").value(false))
                .andExpect(jsonPath("$.deliveryCount").value(2));
    }

    @Test
    void ingestEventReturnsOkWhenDeduplicated() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");
        ObjectNode payload = objectMapper.createObjectNode().put("order_id", "ORD1024");

        when(eventService.ingest(eq(userId), eq("order-ORD1024"), any()))
                .thenReturn(new EventResponse(
                        eventId,
                        "order.created",
                        "ecommerce",
                        payload,
                        "order-ORD1024",
                        2,
                        true,
                        Instant.now()
                ));

        mockMvc.perform(post("/api/v1/events")
                        .header("Authorization", "Bearer " + token)
                        .header("Idempotency-Key", "order-ORD1024")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventType": "order.created",
                                  "source": "ecommerce",
                                  "payload": { "order_id": "ORD1024" }
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deduplicated").value(true));
    }

    @Test
    void ingestEventValidatesRequiredFields() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");

        mockMvc.perform(post("/api/v1/events")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventType": "",
                                  "source": ""
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.eventType").exists())
                .andExpect(jsonPath("$.fieldErrors.source").exists())
                .andExpect(jsonPath("$.fieldErrors.payload").exists());
    }

    @Test
    void listEventsAndGetEventReturnPagedAndSingleResponses() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");
        ObjectNode payload = objectMapper.createObjectNode().put("order_id", "ORD1024");
        EventResponse item = new EventResponse(
                eventId, "order.created", "ecommerce", payload, null, 1, false, Instant.now()
        );

        when(eventService.listEvents(userId, 0, 20))
                .thenReturn(new PageResponse<>(List.of(item), 0, 20, 1, 1));
        when(eventService.getEvent(userId, eventId)).thenReturn(item);

        mockMvc.perform(get("/api/v1/events")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(eventId.toString()))
                .andExpect(jsonPath("$.totalElements").value(1));

        mockMvc.perform(get("/api/v1/events/{id}", eventId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(eventId.toString()));
    }
}
