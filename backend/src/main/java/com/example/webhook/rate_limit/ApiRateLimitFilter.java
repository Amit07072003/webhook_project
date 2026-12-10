package com.example.webhook.rate_limit;

import com.example.webhook.auth.AuthenticatedUser;
import com.example.webhook.common.exception.ApiErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

/**
 * Enforces distributed API rate limits on event ingestion and authentication endpoints,
 * returning HTTP 429 with Retry-After when exceeded.
 */
public class ApiRateLimitFilter extends OncePerRequestFilter {

    private final RedisRateLimiter rateLimiter;
    private final ObjectMapper objectMapper;
    private final int eventsPerSecond;
    private final int authPerMinute;

    public ApiRateLimitFilter(
            RedisRateLimiter rateLimiter,
            ObjectMapper objectMapper,
            int eventsPerSecond,
            int authPerMinute
    ) {
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
        this.eventsPerSecond = eventsPerSecond;
        this.authPerMinute = authPerMinute;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        if ("/api/v1/events".equals(path)) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof AuthenticatedUser user) {
                String key = "rl:api:events:" + user.userId();
                if (!rateLimiter.allow(key, eventsPerSecond, Duration.ofSeconds(1))) {
                    writeTooManyRequests(response, path, 1);
                    return;
                }
            }
        } else if ("/api/v1/auth/login".equals(path) || "/api/v1/auth/register".equals(path)) {
            String key = "rl:api:auth:" + request.getRemoteAddr();
            if (!rateLimiter.allow(key, authPerMinute, Duration.ofMinutes(1))) {
                writeTooManyRequests(response, path, 60);
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private void writeTooManyRequests(
            HttpServletResponse response,
            String path,
            int retryAfterSeconds
    ) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiErrorResponse body = new ApiErrorResponse(
                Instant.now(),
                HttpStatus.TOO_MANY_REQUESTS.value(),
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                "Rate limit exceeded. Please retry later.",
                path
        );
        objectMapper.writeValue(response.getOutputStream(), body);
    }
}
