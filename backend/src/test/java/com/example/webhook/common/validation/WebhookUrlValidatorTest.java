package com.example.webhook.common.validation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WebhookUrlValidatorTest {

    @Test
    void allowsHttpLocalhostInLocalMode() {
        WebhookUrlValidator validator = new WebhookUrlValidator("local");
        assertEquals("http://localhost:8080/webhooks/orders",
                validator.validateAndNormalize("  http://localhost:8080/webhooks/orders  "));
    }

    @Test
    void rejectsHttpLocalhostInProductionMode() {
        WebhookUrlValidator validator = new WebhookUrlValidator("production");
        assertThrows(IllegalArgumentException.class,
                () -> validator.validateAndNormalize("http://localhost:8080/webhooks/orders"));
    }

    @Test
    void rejectsNonLocalhostHttpInLocalMode() {
        WebhookUrlValidator validator = new WebhookUrlValidator("local");
        assertThrows(IllegalArgumentException.class,
                () -> validator.validateAndNormalize("http://example.com/webhooks"));
    }

    @Test
    void rejectsUnsupportedSchemesAndMalformedUrls() {
        WebhookUrlValidator validator = new WebhookUrlValidator("local");
        assertThrows(IllegalArgumentException.class, () -> validator.validateAndNormalize("ftp://example.com/file"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateAndNormalize("not a url"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateAndNormalize("https://user:pass@example.com/hook"));
    }

    @Test
    void rejectsLoopbackPrivateAndMetadataAddresses() {
        WebhookUrlValidator validator = new WebhookUrlValidator("production");
        assertThrows(IllegalArgumentException.class, () -> validator.validateAndNormalize("https://127.0.0.1/hook"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateAndNormalize("https://10.0.0.5/hook"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateAndNormalize("https://192.168.1.10/hook"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateAndNormalize("https://169.254.169.254/latest"));
        assertThrows(IllegalArgumentException.class, () -> validator.validateAndNormalize("https://metadata.google.internal/computeMetadata"));
    }
}
