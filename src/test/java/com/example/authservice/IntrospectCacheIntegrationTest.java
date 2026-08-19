package com.example.authservice;

import com.example.authservice.api.dto.IntrospectResponse;
import com.example.authservice.api.dto.TokenResponse;
import com.example.authservice.application.port.IntrospectCache;
import com.example.authservice.domain.model.User;
import com.example.authservice.domain.model.UserStatus;
import com.example.authservice.domain.repository.UserRepository;
import com.example.authservice.infra.cache.RedisIntrospectCache;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end introspection caching against real Postgres and Redis containers.
 *
 * <p>Cache hits are proven the honest way: the user is blocked in the database
 * between two introspections. A second "active" answer can only have come from
 * Redis, since re-validation would have seen the blocked user.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class IntrospectCacheIntegrationTest {

    private static final long TTL_SECONDS = 120;

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("authdb")
            .withUsername("auth")
            .withPassword("auth");

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("redis.enabled", () -> "true");
        registry.add("spring.data.redis.url",
                () -> "redis://" + redis.getHost() + ":" + redis.getMappedPort(6379));
        registry.add("cache.introspect.ttl-seconds", () -> TTL_SECONDS);
    }

    @Autowired
    TestRestTemplate rest;

    @Autowired
    StringRedisTemplate redisTemplate;

    @Autowired
    UserRepository users;

    @Autowired
    IntrospectCache introspectCache;

    private <T> ResponseEntity<T> post(String path, Object body, String clientIp, Class<T> type) {
        HttpHeaders headers = new HttpHeaders();
        headers.add("X-Forwarded-For", clientIp);
        return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(body, headers), type);
    }

    private TokenResponse register(String email, String ip) {
        ResponseEntity<TokenResponse> response = post(
                "/auth/register", Map.of("email", email, "password", "s3cret-pass"), ip, TokenResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        return response.getBody();
    }

    private IntrospectResponse introspect(String token, String ip) {
        ResponseEntity<IntrospectResponse> response = post(
                "/auth/introspect", Map.of("token", token), ip, IntrospectResponse.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    @Test
    void redisBackedCacheIsWiredWhenRedisIsEnabled() {
        assertThat(introspectCache).isInstanceOf(RedisIntrospectCache.class);
    }

    @Test
    void secondIntrospectIsServedFromTheCache() {
        String ip = "10.1.0.1";
        String email = "cache-hit@example.com";
        String accessToken = register(email, ip).accessToken();

        // 1st introspect: cache miss -> validates and caches.
        IntrospectResponse first = introspect(accessToken, ip);
        assertThat(first.active()).isTrue();
        assertThat(first.email()).isEqualTo(email);
        assertThat(redisTemplate.hasKey(RedisIntrospectCache.key(accessToken))).isTrue();

        // Block the user behind the cache's back: re-validation would now answer inactive.
        blockUser(first.userId());

        // 2nd introspect: still active -> it came from Redis, not from the database.
        IntrospectResponse second = introspect(accessToken, ip);
        assertThat(second.active()).isTrue();
        assertThat(second.userId()).isEqualTo(first.userId());
        assertThat(second.email()).isEqualTo(email);
    }

    @Test
    void cachedEntryUsesTheConfiguredTtl() {
        String ip = "10.1.0.2";
        String accessToken = register("cache-ttl@example.com", ip).accessToken();

        introspect(accessToken, ip);

        Long ttl = redisTemplate.getExpire(RedisIntrospectCache.key(accessToken), TimeUnit.SECONDS);
        assertThat(ttl).isNotNull();
        assertThat(ttl).isPositive().isLessThanOrEqualTo(TTL_SECONDS);
        assertThat(ttl).isGreaterThan(TTL_SECONDS - 15);
    }

    @Test
    void theCacheKeyNeverContainsTheRawToken() {
        String ip = "10.1.0.3";
        String accessToken = register("cache-key@example.com", ip).accessToken();

        introspect(accessToken, ip);

        String key = RedisIntrospectCache.key(accessToken);
        assertThat(key).startsWith("introspect:").doesNotContain(accessToken);
        assertThat(redisTemplate.keys("introspect:*")).contains(key);
        assertThat(redisTemplate.keys("*" + accessToken + "*")).isEmpty();
    }

    @Test
    void logoutInvalidatesTheCachedIntrospection() {
        String ip = "10.1.0.4";
        String email = "cache-logout@example.com";
        TokenResponse tokens = register(email, ip);
        String accessToken = tokens.accessToken();

        IntrospectResponse first = introspect(accessToken, ip);
        assertThat(first.active()).isTrue();
        assertThat(redisTemplate.hasKey(RedisIntrospectCache.key(accessToken))).isTrue();

        blockUser(first.userId());

        Map<String, String> body = new HashMap<>();
        body.put("refreshToken", tokens.refreshToken());
        body.put("accessToken", accessToken);
        ResponseEntity<Void> logout = post("/auth/logout", body, ip, Void.class);
        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        // The entry is gone...
        assertThat(redisTemplate.hasKey(RedisIntrospectCache.key(accessToken))).isFalse();
        // ...so the next introspect re-validates and sees the blocked user.
        assertThat(introspect(accessToken, ip).active()).isFalse();
    }

    @Test
    void logoutWithoutAnAccessTokenLeavesOtherEntriesAlone() {
        String ip = "10.1.0.5";
        TokenResponse tokens = register("cache-logout-partial@example.com", ip);

        introspect(tokens.accessToken(), ip);
        assertThat(redisTemplate.hasKey(RedisIntrospectCache.key(tokens.accessToken()))).isTrue();

        ResponseEntity<Void> logout = post(
                "/auth/logout", Map.of("refreshToken", tokens.refreshToken()), ip, Void.class);
        assertThat(logout.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(redisTemplate.hasKey(RedisIntrospectCache.key(tokens.accessToken()))).isTrue();
    }

    private void blockUser(UUID userId) {
        User user = users.findById(userId).orElseThrow();
        users.save(user.withStatus(UserStatus.BLOCKED));
    }
}
