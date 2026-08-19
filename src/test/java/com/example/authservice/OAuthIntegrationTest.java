package com.example.authservice;

import com.example.authservice.api.dto.IntrospectResponse;
import com.example.authservice.api.dto.TokenResponse;
import com.example.authservice.application.port.OAuthUserInfoClient;
import com.example.authservice.application.port.OAuthUserInfoClient.OAuthUserInfo;
import com.example.authservice.domain.model.OAuthProvider;
import com.example.authservice.domain.model.User;
import com.example.authservice.infra.repository.UserJpaRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.net.HttpURLConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

// These flows are about auth, not caching: the no-op cache keeps them hermetic
// (no Redis container) and free of cross-test cache pollution.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "redis.enabled=false")
@Testcontainers
class OAuthIntegrationTest {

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

    @Autowired
    UserJpaRepository users;

    @LocalServerPort
    int port;

    /** Perfil do provedor é mockado — não fazemos handshake real com Google/GitHub. */
    @MockitoBean
    OAuthUserInfoClient userInfoClient;

    private User dbUser(String email) {
        return users.findByEmail(email).orElseThrow().toDomain();
    }

    private boolean introspectActive(String accessToken, String expectedEmail) {
        ResponseEntity<IntrospectResponse> resp = rest.postForEntity(
                "/auth/introspect", Map.of("token", accessToken), IntrospectResponse.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isNotNull();
        assertThat(resp.getBody().email()).isEqualTo(expectedEmail);
        return resp.getBody().active();
    }

    @Test
    void googleCallbackCreatesUserWithoutPasswordAndReturnsJwt() {
        String email = "google-new@example.com";
        when(userInfoClient.fetch(eq(OAuthProvider.GOOGLE), any(), any()))
                .thenReturn(new OAuthUserInfo("google-123", email, "Google New"));

        ResponseEntity<TokenResponse> resp = rest.getForEntity(
                "/auth/google/callback?code=mock-code", TokenResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(resp.getBody()).isNotNull();
        String accessToken = resp.getBody().accessToken();
        assertThat(accessToken).isNotBlank();
        assertThat(resp.getBody().refreshToken()).isNotBlank();

        // JWT válido e ativo
        assertThat(introspectActive(accessToken, email)).isTrue();

        // Usuário criado sem senha, com google_id e name
        User u = dbUser(email);
        assertThat(u.googleId()).isEqualTo("google-123");
        assertThat(u.githubId()).isNull();
        assertThat(u.password()).isNull();
        assertThat(u.name()).isEqualTo("Google New");
    }

    @Test
    void githubCallbackWithPrivateEmailCreatesUser() {
        String email = "github-private@example.com";
        // O client (mockado) já resolveu o e-mail privado via /user/emails.
        when(userInfoClient.fetch(eq(OAuthProvider.GITHUB), any(), any()))
                .thenReturn(new OAuthUserInfo("gh-777", email, "GitHub Dev"));

        ResponseEntity<TokenResponse> resp = rest.getForEntity(
                "/auth/github/callback?code=mock-code", TokenResponse.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        String accessToken = resp.getBody().accessToken();
        assertThat(introspectActive(accessToken, email)).isTrue();

        User u = dbUser(email);
        assertThat(u.githubId()).isEqualTo("gh-777");
        assertThat(u.googleId()).isNull();
        assertThat(u.password()).isNull();
    }

    @Test
    void googleCallbackLinksToExistingPasswordAccount() {
        String email = "existing@example.com";

        // Conta pré-existente criada por senha (register)
        ResponseEntity<TokenResponse> register = rest.postForEntity(
                "/auth/register", Map.of("email", email, "password", "s3cret-pass"), TokenResponse.class);
        assertThat(register.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        UUID existingId = dbUser(email).id();
        assertThat(dbUser(email).password()).isNotNull();

        // Login Google com o MESMO e-mail -> vincula, não cria conta nova
        when(userInfoClient.fetch(eq(OAuthProvider.GOOGLE), any(), any()))
                .thenReturn(new OAuthUserInfo("google-link-999", email, "Existing User"));

        ResponseEntity<TokenResponse> resp = rest.getForEntity(
                "/auth/google/callback?code=mock-code", TokenResponse.class);
        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(introspectActive(resp.getBody().accessToken(), email)).isTrue();

        // Mesmo usuário, agora com google_id vinculado e senha preservada
        User linked = dbUser(email);
        assertThat(linked.id()).isEqualTo(existingId);
        assertThat(linked.googleId()).isEqualTo("google-link-999");
        assertThat(linked.password()).isNotNull();
    }

    @Test
    void authorizeEndpointRedirectsToProvider() {
        // Client que NÃO segue redirects, para inspecionar o 302 -> Google.
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory() {
            @Override
            protected void prepareConnection(HttpURLConnection connection, String httpMethod)
                    throws IOException {
                super.prepareConnection(connection, httpMethod);
                connection.setInstanceFollowRedirects(false);
            }
        };
        RestTemplate noFollow = new RestTemplate(factory);

        ResponseEntity<Void> resp = noFollow.getForEntity(
                "http://localhost:" + port + "/auth/google", Void.class);

        assertThat(resp.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(resp.getHeaders().getLocation()).isNotNull();
        assertThat(resp.getHeaders().getLocation().toString())
                .contains("accounts.google.com")
                .contains("client_id=")
                .contains("redirect_uri=");
    }
}
