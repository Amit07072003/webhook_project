package com.example.webhook.analytics;

import com.example.webhook.analytics.dto.AnalyticsOverviewResponse;
import com.example.webhook.analytics.dto.EndpointAnalyticsResponse;
import com.example.webhook.auth.AuthenticatedUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/analytics")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/overview")
    public AnalyticsOverviewResponse getOverview(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        return analyticsService.getOverview(currentUser.userId());
    }

    @GetMapping("/endpoints")
    public List<EndpointAnalyticsResponse> getEndpointAnalytics(
            @AuthenticationPrincipal AuthenticatedUser currentUser
    ) {
        return analyticsService.getEndpointAnalytics(currentUser.userId());
    }
}
