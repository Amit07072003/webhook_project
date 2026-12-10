package com.example.webhook.rate_limit;

import com.example.webhook.auth.JwtAuthenticationFilter;
import com.example.webhook.auth.JwtService;
import com.example.webhook.common.exception.GlobalExceptionHandler;
import com.example.webhook.config.SecurityConfig;
import com.example.webhook.event.EventController;
import com.example.webhook.event.EventService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EventController.class)
@Import({
        SecurityConfig.class,
        JwtService.class,
        JwtAuthenticationFilter.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "app.jwt.secret=test-only-jwt-secret-key-at-least-32-bytes-long",
        "app.jwt.expiration-ms=60000",
        "app.rate-limit.events-per-second=10"
})
class ApiRateLimitFilterTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private EventService eventService;

    @MockBean
    private RedisRateLimiter rateLimiter;

    @Test
    void returns429WithRetryAfterWhenEventIngestionRateLimitExceeded() throws Exception {
        UUID userId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");

        when(rateLimiter.allow("rl:api:events:" + userId, 10, Duration.ofSeconds(1)))
                .thenReturn(false);

        mockMvc.perform(post("/api/v1/events")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "eventType": "order.created",
                                  "source": "ecommerce",
                                  "payload": { "order_id": "ORD1" }
                                }
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "1"))
                .andExpect(jsonPath("$.status").value(429));
    }
}
