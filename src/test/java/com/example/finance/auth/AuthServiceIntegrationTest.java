package com.example.finance.auth;

import com.example.finance.TestcontainersConfiguration;
import com.example.finance.auth.dto.*;
import com.example.finance.common.*;
import com.example.finance.security.TokenResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class AuthServiceIntegrationTest {

    @Autowired AuthService authService;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        for (String table : List.of("transactions", "budgets", "recurring_rules",
                "categories", "accounts", "users")) {
            jdbc.update("DELETE FROM " + table);
        }
    }

    @Test
    void register_thenLogin_returnsToken() {
        authService.register(new RegisterRequest("Me@Example.com", "password123"));

        TokenResponse token = authService.login(new LoginRequest("me@example.com", "password123"));

        assertThat(token.accessToken()).isNotBlank();
    }

    @Test
    void register_storesBcryptHash_notPlainPassword() {
        authService.register(new RegisterRequest("me@example.com", "password123"));

        String stored = jdbc.queryForObject(
                "SELECT password_hash FROM users WHERE email = ?", String.class, "me@example.com");

        assertThat(stored).startsWith("$2").isNotEqualTo("password123");
    }

    @Test
    void register_duplicateEmail_isRejected_evenWithDifferentCase() {
        authService.register(new RegisterRequest("me@example.com", "password123"));

        assertThatThrownBy(() -> authService.register(new RegisterRequest("ME@example.com", "password456")))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void login_withWrongPassword_orUnknownEmail_failsTheSameWay() {
        authService.register(new RegisterRequest("me@example.com", "password123"));

        assertThatThrownBy(() -> authService.login(new LoginRequest("me@example.com", "wrong-password")))
                .isInstanceOf(AuthenticationFailedException.class);
        assertThatThrownBy(() -> authService.login(new LoginRequest("nobody@example.com", "password123")))
                .isInstanceOf(AuthenticationFailedException.class);
    }
}