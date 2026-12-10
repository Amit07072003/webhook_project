package com.example.webhook.auth;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private static final String TEST_SECRET = "test-only-jwt-secret-key-at-least-32-bytes-long";

    @Test
    void generateAndParseTokenRoundTrip() {
        JwtService jwtService = new JwtService(TEST_SECRET, 60_000L);
        UUID userId = UUID.randomUUID();

        String token = jwtService.generateToken(userId, "dev@example.com");
        Optional<AuthenticatedUser> parsed = jwtService.parseToken(token);

        assertTrue(parsed.isPresent());
        assertEquals(userId, parsed.get().userId());
        assertEquals("dev@example.com", parsed.get().email());
    }

    @Test
    void rejectsTamperedToken() {
        JwtService jwtService = new JwtService(TEST_SECRET, 60_000L);
        String token = jwtService.generateToken(UUID.randomUUID(), "dev@example.com");

        String tampered = token.substring(0, token.length() - 4) + "xxxx";
        assertTrue(jwtService.parseToken(tampered).isEmpty());
    }

    @Test
    void rejectsShortSecret() {
        assertThrows(IllegalStateException.class, () -> new JwtService("too-short", 60_000L));
    }
}
