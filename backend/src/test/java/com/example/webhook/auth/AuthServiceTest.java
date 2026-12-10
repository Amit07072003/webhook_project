package com.example.webhook.auth;

import com.example.webhook.auth.dto.AuthResponse;
import com.example.webhook.auth.dto.LoginRequest;
import com.example.webhook.auth.dto.RegisterRequest;
import com.example.webhook.auth.entity.User;
import com.example.webhook.common.exception.DuplicateResourceException;
import com.example.webhook.common.exception.UnauthorizedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;

    private PasswordEncoder passwordEncoder;
    private JwtService jwtService;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        jwtService = new JwtService("test-only-jwt-secret-key-at-least-32-bytes-long", 60_000L);
        authService = new AuthService(userRepository, passwordEncoder, jwtService);
    }

    @Test
    void registerHashesPasswordAndReturnsToken() {
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        AuthResponse response = authService.register(new RegisterRequest("Alice", "Alice@Example.com", "strongPass123"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());

        User saved = captor.getValue();
        assertEquals("alice@example.com", saved.getEmail());
        assertNotEquals("strongPass123", saved.getPasswordHash());
        assertTrue(passwordEncoder.matches("strongPass123", saved.getPasswordHash()));
        assertNotNull(response.accessToken());
        assertEquals("alice@example.com", response.user().email());
    }

    @Test
    void registerRejectsDuplicateEmail() {
        when(userRepository.existsByEmail("alice@example.com")).thenReturn(true);

        assertThrows(DuplicateResourceException.class,
                () -> authService.register(new RegisterRequest("Alice", "alice@example.com", "strongPass123")));
        verify(userRepository, never()).save(any());
    }

    @Test
    void loginVerifiesPasswordAndReturnsJwt() {
        User user = new User(UUID.randomUUID(), "Alice", "alice@example.com", passwordEncoder.encode("strongPass123"));
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));

        AuthResponse response = authService.login(new LoginRequest("alice@example.com", "strongPass123"));

        assertNotNull(response.accessToken());
        assertEquals("alice@example.com", response.user().email());
    }

    @Test
    void loginRejectsWrongPassword() {
        User user = new User(UUID.randomUUID(), "Alice", "alice@example.com", passwordEncoder.encode("strongPass123"));
        when(userRepository.findByEmail("alice@example.com")).thenReturn(Optional.of(user));

        assertThrows(UnauthorizedException.class,
                () -> authService.login(new LoginRequest("alice@example.com", "wrongPass123")));
    }
}
