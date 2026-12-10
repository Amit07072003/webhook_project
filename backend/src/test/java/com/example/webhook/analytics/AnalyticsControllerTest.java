package com.example.webhook.analytics;

import com.example.webhook.analytics.dto.AnalyticsOverviewResponse;
import com.example.webhook.analytics.dto.EndpointAnalyticsResponse;
import com.example.webhook.auth.JwtAuthenticationFilter;
import com.example.webhook.auth.JwtService;
import com.example.webhook.common.exception.GlobalExceptionHandler;
import com.example.webhook.config.SecurityConfig;
import com.example.webhook.endpoint.entity.EndpointStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AnalyticsController.class)
@Import({SecurityConfig.class, JwtService.class, JwtAuthenticationFilter.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = {
        "app.jwt.secret=test-only-jwt-secret-key-at-least-32-bytes-long",
        "app.jwt.expiration-ms=60000"
})
class AnalyticsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private AnalyticsService analyticsService;

    @Test
    void analyticsRequireAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/analytics/overview"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void overviewAndEndpointAnalyticsReturnDataWithJwt() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID endpointId = UUID.randomUUID();
        String token = jwtService.generateToken(userId, "alice@example.com");

        when(analyticsService.getOverview(userId))
                .thenReturn(new AnalyticsOverviewResponse(5, 10, 8, 1, 1, 0, 42.0, List.of()));
        when(analyticsService.getEndpointAnalytics(userId))
                .thenReturn(List.of(new EndpointAnalyticsResponse(
                        endpointId, "Orders", "http://localhost:9000", EndpointStatus.ACTIVE,
                        10, 8, 1, 1, 0, 80.0, 42.0
                )));

        mockMvc.perform(get("/api/v1/analytics/overview")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalEvents").value(5))
                .andExpect(jsonPath("$.successfulDeliveries").value(8));

        mockMvc.perform(get("/api/v1/analytics/endpoints")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].successRatePercent").value(80.0));
    }
}
