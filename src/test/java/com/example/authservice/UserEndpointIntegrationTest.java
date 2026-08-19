package com.example.authservice;

import com.example.authservice.api.dto.UserResponse;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// These flows are about auth, not caching: the no-op cache keeps them hermetic
// (no Redis container) and free of cross-test cache pollution.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "redis.enabled=false")
@Testcontainers
class UserEndpointIntegrationTest {

    /** Matches the default in application.yml (internal.api.key -> dev-secret-key). */
    private static final String VALID_API_KEY = "dev-secret-key";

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

    private <T> ResponseEntity<T> getUser(String userId, String apiKey, Class<T> type) {
        HttpHeaders headers = new HttpHeaders();
        if (apiKey != null) {
            headers.add("X-Internal-Api-Key", apiKey);
        }
        return rest.exchange("/users/" + userId, HttpMethod.GET, new HttpEntity<>(headers), type);
    }

    /** Registers a user and returns its id (resolved via token introspection). */
    private UUID createUser(String email, String password) {
        String ip = UUID.randomUUID().toString();
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Forwarded-For", ip);
        ResponseEntity<TokenResponse> register = rest.exchange(
                "/auth/register", HttpMethod.POST,
                new HttpEntity<>(Map.of("email", email, "password", password), headers),
                TokenResponse.class);
        assertThat(register.getStatusCode()).isEqualTo(HttpStatus.CREATED);

        ResponseEntity<IntrospectResponse> introspect = rest.exchange(
                "/auth/introspect", HttpMethod.POST,
                new HttpEntity<>(Map.of("token", register.getBody().accessToken()), headers),
                IntrospectResponse.class);
        return introspect.getBody().userId();
    }

    @Test
    void withoutApiKeyReturns401() {
        UUID userId = createUser("no-key@example.com", "s3cret-pass");
        ResponseEntity<String> response = getUser(userId.toString(), null, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void withWrongApiKeyReturns401() {
        UUID userId = createUser("wrong-key@example.com", "s3cret-pass");
        ResponseEntity<String> response = getUser(userId.toString(), "wrong-key", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void withValidApiKeyReturns200AndEmail() {
        String email = "valid-key@example.com";
        UUID userId = createUser(email, "s3cret-pass");

        ResponseEntity<UserResponse> response = getUser(userId.toString(), VALID_API_KEY, UserResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().userId()).isEqualTo(userId);
        assertThat(response.getBody().email()).isEqualTo(email);
        assertThat(response.getBody().status()).isEqualTo("ACTIVE");
    }

    @Test
    void unknownUserReturns404() {
        ResponseEntity<String> response = getUser(UUID.randomUUID().toString(), VALID_API_KEY, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
