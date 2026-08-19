package com.example.authservice;

import com.example.authservice.api.dto.IntrospectResponse;
import com.example.authservice.api.dto.TokenResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// These flows are about auth, not caching: the no-op cache keeps them hermetic
// (no Redis container) and free of cross-test cache pollution.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "redis.enabled=false")
@Testcontainers
class AuthFlowIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("authdb")
            .withUsername("auth")
            .withPassword("auth");

    @DynamicPropertySource
    static void datasourceProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired
    TestRestTemplate rest;

    /** Each test uses its own client IP so the per-IP rate limiter stays deterministic. */
    private <T> ResponseEntity<T> post(String path, Object body, String clientIp, Class<T> type) {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Forwarded-For", clientIp);
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), type);
    }

    @Test
    void fullAuthFlow() {
        String ip = "10.0.0.1";
        String email = "alice@example.com";
        String password = "s3cret-pass";

        // 1. Register -> access + refresh tokens
        ResponseEntity<TokenResponse> register = post(
                "/auth/register", Map.of("email", email, "password", password), ip, TokenResponse.class);
        assertThat(register.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(register.getBody()).isNotNull();
        assertThat(register.getBody().accessToken()).isNotBlank();
        assertThat(register.getBody().refreshToken()).isNotBlank();

        // 2. Login -> access + refresh tokens
        ResponseEntity<TokenResponse> login = post(
                "/auth/login", Map.of("email", email, "password", password), ip, TokenResponse.class);
        assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
        String accessToken = login.getBody().accessToken();
        String refreshToken = login.getBody().refreshToken();

        // 3. Introspect with a valid access token -> active
        ResponseEntity<IntrospectResponse> introspect = post(
                "/auth/introspect", Map.of("token", accessToken), ip, IntrospectResponse.class);
        assertThat(introspect.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(introspect.getBody().active()).isTrue();
        assertThat(introspect.getBody().email()).isEqualTo(email);
        assertThat(introspect.getBody().userId()).isNotNull();

        // 4. Logout -> revokes the refresh token of this device
        ResponseEntity<Void> logout = post(
                "/auth/logout", Map.of("refreshToken", refreshToken), ip, Void.class);
        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        // 5. Introspect after logout -> STILL active (JWT is stateless)
        ResponseEntity<IntrospectResponse> afterLogout = post(
                "/auth/introspect", Map.of("token", accessToken), ip, IntrospectResponse.class);
        assertThat(afterLogout.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(afterLogout.getBody().active()).isTrue();

        // 6. Refresh with the revoked token -> error (401)
        ResponseEntity<String> refresh = post(
                "/auth/refresh", Map.of("refreshToken", refreshToken), ip, String.class);
        assertThat(refresh.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void loginRateLimitReturns429AfterFiveAttempts() {
        String ip = "10.0.0.2";
        String email = "bob@example.com";
        post("/auth/register",
                Map.of("email", email, "password", "another-pass"), ip, TokenResponse.class);

        Map<String, String> wrong = Map.of("email", email, "password", "wrong-pass");
        // 5 allowed attempts (all 401 invalid credentials)
        for (int i = 0; i < 5; i++) {
            ResponseEntity<String> r = post("/auth/login", wrong, ip, String.class);
            assertThat(r.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
        // 6th within the same minute is throttled
        ResponseEntity<String> throttled = post("/auth/login", wrong, ip, String.class);
        assertThat(throttled.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }
}
