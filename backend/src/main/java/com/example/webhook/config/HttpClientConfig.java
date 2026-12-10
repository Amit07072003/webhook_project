package com.example.webhook.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class HttpClientConfig {

    @Bean
    public HttpClient webhookHttpClient(
            @Value("${app.http.connect-timeout-ms:5000}") long connectTimeoutMs
    ) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                // Never follow redirects automatically so SSRF validation cannot be bypassed via 302.
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }
}
