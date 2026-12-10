package com.example.webhook.endpoint;

import com.example.webhook.auth.JwtAuthenticationFilter;
import com.example.webhook.auth.JwtService;
import com.example.webhook.common.exception.GlobalExceptionHandler;
import com.example.webhook.common.exception.ResourceNotFoundException;
import com.example.webhook.config.SecurityConfig;
import com.example.webhook.endpoint.dto.EndpointResponse;
import com.example.webhook.endpoint.dto.EndpointStatsResponse;
import com.example.webhook.endpoint.entity.EndpointStatus;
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
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EndpointController.class)
@Import({SecurityConfig.class, JwtService.class, JwtAuthenticationFilter.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.jwt.secret=test-only-jwt-secret-key-at-least-32-bytes-long",
        "app.jwt.expiration-ms=60000"
})
class EndpointControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private EndpointService endpointService;

    @Test
    void endpointsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/endpoints"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication is required"));
    }

    @Test
    void createEndpointReturnsCreated() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");

        EndpointResponse response = new EndpointResponse(
                endpointId,
                "Orders Hook",
                "http://localhost:9000/orders",
                EndpointStatus.ACTIVE,
                10,
                List.of("order.created"),
                Instant.now(),
                Instant.now()
        );
        when(endpointService.createEndpoint(eq(userId), any())).thenReturn(response);

        mockMvc.perform(post("/api/v1/endpoints")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Orders Hook",
                                  "url": "http://localhost:9000/orders",
                                  "rateLimitPerSecond": 10,
                                  "eventTypes": ["order.created"]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(endpointId.toString()))
                .andExpect(jsonPath("$.name").value("Orders Hook"))
                .andExpect(jsonPath("$.eventTypes[0]").value("order.created"));
    }

    @Test
    void createEndpointValidatesInput() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");

        mockMvc.perform(post("/api/v1/endpoints")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "",
                                  "url": "",
                                  "rateLimitPerSecond": 0
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.fieldErrors.name").exists())
                .andExpect(jsonPath("$.fieldErrors.url").exists())
                .andExpect(jsonPath("$.fieldErrors.rateLimitPerSecond").exists());
    }

    @Test
    void getEndpointReturnsNotFoundWhenMissingOrNotOwned() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");

        when(endpointService.getEndpoint(userId, endpointId))
                .thenThrow(new ResourceNotFoundException("Webhook endpoint not found"));

        mockMvc.perform(get("/api/v1/endpoints/{id}", endpointId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Webhook endpoint not found"));
    }

    @Test
    void updateDeleteSubscriptionsAndStatsWorkWithJwt() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");

        EndpointResponse updated = new EndpointResponse(
                endpointId,
                "Orders Hook V2",
                "http://localhost:9000/v2",
                EndpointStatus.INACTIVE,
                25,
                List.of("order.paid"),
                Instant.now(),
                Instant.now()
        );
        when(endpointService.updateEndpoint(eq(userId), eq(endpointId), any())).thenReturn(updated);
        when(endpointService.updateSubscriptions(eq(userId), eq(endpointId), any())).thenReturn(updated);
        when(endpointService.getEndpointStats(userId, endpointId))
                .thenReturn(new EndpointStatsResponse(endpointId, 0, 0, 0, 0, 0, 0.0, null));
        doNothing().when(endpointService).deleteEndpoint(userId, endpointId);

        mockMvc.perform(put("/api/v1/endpoints/{id}", endpointId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Orders Hook V2",
                                  "url": "http://localhost:9000/v2",
                                  "status": "INACTIVE",
                                  "rateLimitPerSecond": 25
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"));

        mockMvc.perform(put("/api/v1/endpoints/{id}/subscriptions", endpointId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventTypes": ["order.paid"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventTypes[0]").value("order.paid"));

        mockMvc.perform(get("/api/v1/endpoints/{id}/stats", endpointId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.endpointId").value(endpointId.toString()));

        mockMvc.perform(delete("/api/v1/endpoints/{id}", endpointId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
    }
}
