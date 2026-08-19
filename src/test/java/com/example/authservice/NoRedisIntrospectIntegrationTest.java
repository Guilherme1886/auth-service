package com.example.authservice;

import com.example.authservice.api.dto.IntrospectResponse;
import com.example.authservice.api.dto.TokenResponse;
import com.example.authservice.application.port.IntrospectCache;
import com.example.authservice.infra.cache.NoOpIntrospectCache;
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

/**
 * With {@code redis.enabled=false} there is no Redis container at all: the app
 * must boot on the no-op cache and every auth flow must keep working.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "redis.enabled=false")
@Testcontainers
class NoRedisIntrospectIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("authdb")
            .withUsername("auth")
            .withPassword("auth");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        // Point at a port nothing listens on: nothing may ever try to reach it.
        registry.add("spring.data.redis.url", () -> "redis://localhost:6399");
    }

    @Autowired
    TestRestTemplate rest;

    @Autowired
    IntrospectCache introspectCache;

    private <T> ResponseEntity<T> post(String path, Object body, String clientIp, Class<T> type) {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Forwarded-For", clientIp);
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), type);
    }

    @Test
    void noOpCacheIsWiredWhenRedisIsDisabled() {
        assertThat(introspectCache).isInstanceOf(NoOpIntrospectCache.class);
    }

    @Test
    void theFullFlowWorksWithoutRedis() {
        String ip = "10.2.0.1";
        String email = "no-redis@example.com";

        ResponseEntity<TokenResponse> register = post(
                "/auth/register", Map.of("email", email, "password", "s3cret-pass"), ip, TokenResponse.class);
        assertThat(register.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        String accessToken = register.getBody().accessToken();
        String refreshToken = register.getBody().refreshToken();

        // Introspect twice: both calls take the validation path and both answer active.
        for (int i = 0; i < 2; i++) {
            ResponseEntity<IntrospectResponse> introspect = post(
                    "/auth/introspect", Map.of("token", accessToken), ip, IntrospectResponse.class);
            assertThat(introspect.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(introspect.getBody().active()).isTrue();
            assertThat(introspect.getBody().email()).isEqualTo(email);
        }

        // Logout still succeeds even though evict has nowhere to go.
        ResponseEntity<Void> logout = post(
                "/auth/logout",
                Map.of("refreshToken", refreshToken, "accessToken", accessToken),
                ip, Void.class);
        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(introspectCache.get(accessToken)).isEmpty();
    }
}
