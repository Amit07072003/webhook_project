package com.example.webhook.delivery;

import com.example.webhook.common.validation.WebhookUrlValidator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.UUID;

/**
 * Sends outbound webhook HTTP POST requests with strict timeouts, SSRF re-validation,
 * and bounded response reading.
 */
@Component
public class WebhookHttpSender {

    private final HttpClient httpClient;
    private final WebhookUrlValidator urlValidator;
    private final Duration requestTimeout;

    public WebhookHttpSender(
            HttpClient httpClient,
            WebhookUrlValidator urlValidator,
            @Value("${app.http.request-timeout-ms:10000}") long requestTimeoutMs
    ) {
        this.httpClient = httpClient;
        this.urlValidator = urlValidator;
        this.requestTimeout = Duration.ofMillis(requestTimeoutMs);
    }

    public HttpSendResult send(String targetUrl, UUID eventId, String eventType, String jsonBody) {
        long startNanos = System.nanoTime();
        try {
            // Re-validate URL and DNS resolution right before connecting to prevent DNS-rebinding SSRF.
            String validatedUrl = urlValidator.validateAndNormalize(targetUrl);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(validatedUrl))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .header("X-Event-Id", eventId.toString())
                    .header("X-Event-Type", eventType)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            // Discard body to avoid unbounded memory usage from large/malicious responses.
            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
            Long retryAfterSeconds = parseRetryAfterSeconds(response);
            return HttpSendResult.fromStatus(response.statusCode(), elapsedMs, retryAfterSeconds);
        } catch (HttpTimeoutException ex) {
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
            return HttpSendResult.error("TIMEOUT", "Request timed out: " + ex.getMessage(), elapsedMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
            return HttpSendResult.error("INTERRUPTED", "Delivery worker interrupted", elapsedMs);
        } catch (Exception ex) {
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
            String message = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
            return HttpSendResult.error(ex.getClass().getSimpleName(), message, elapsedMs);
        }
    }

    private Long parseRetryAfterSeconds(HttpResponse<Void> response) {
        if (response.statusCode() != 429) {
            return null;
        }
        return response.headers().firstValue("Retry-After")
                .map(String::trim)
                .map(value -> {
                    try {
                        long seconds = Long.parseLong(value);
                        return seconds > 0 ? seconds : null;
                    } catch (NumberFormatException ex) {
                        return null;
                    }
                })
                .orElse(null);
    }

    public record HttpSendResult(
            Integer httpStatus,
            long responseTimeMs,
            String errorType,
            String errorMessage,
            Long retryAfterSeconds
    ) {
        public static HttpSendResult fromStatus(int status, long responseTimeMs) {
            return new HttpSendResult(status, responseTimeMs, null, null, null);
        }

        public static HttpSendResult fromStatus(int status, long responseTimeMs, Long retryAfterSeconds) {
            return new HttpSendResult(status, responseTimeMs, null, null, retryAfterSeconds);
        }

        public static HttpSendResult error(String errorType, String errorMessage, long responseTimeMs) {
            return new HttpSendResult(null, responseTimeMs, errorType, errorMessage, null);
        }

        public boolean is2xx() {
            return httpStatus != null && httpStatus >= 200 && httpStatus < 300;
        }
    }
}
