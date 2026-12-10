package com.example.webhook;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;

class WebhookApplicationTests {

    @Test
    void applicationClassLoads() {
        WebhookApplication app = new WebhookApplication();
        assertNotNull(app);
    }
}
