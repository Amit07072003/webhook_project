package com.example.webhook.auth;

import java.util.UUID;

public record AuthenticatedUser(UUID userId, String email) {
}
