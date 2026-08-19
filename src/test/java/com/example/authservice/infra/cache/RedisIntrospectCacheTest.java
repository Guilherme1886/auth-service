package com.example.authservice.infra.cache;

import com.example.authservice.application.usecase.IntrospectionResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** Exercises the Redis cache against a real Redis (Testcontainers). */
@Testcontainers
class RedisIntrospectCacheTest {

    private static final Duration TTL = Duration.ofSeconds(300);

    @Container
    static GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    static StringRedisTemplate template;

    @BeforeAll
    static void startTemplate() {
        LettuceConnectionFactory factory =
                new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
        factory.afterPropertiesSet();
        template = new StringRedisTemplate(factory);
        template.afterPropertiesSet();
    }

    @AfterEach
    void flush() {
        template.execute((RedisCallback<Void>) connection -> {
            connection.serverCommands().flushAll();
            return null;
        });
    }

    private RedisIntrospectCache cache() {
        return new RedisIntrospectCache(template, new ObjectMapper(), TTL);
    }

    @Test
    void putThenGetReturnsTheStoredResult() {
        RedisIntrospectCache cache = cache();
        UUID userId = UUID.randomUUID();
        IntrospectionResult stored = IntrospectionResult.active(userId, "alice@example.com");

        cache.put("token-abc", stored);

        Optional<IntrospectionResult> found = cache.get("token-abc");
        assertThat(found).contains(stored);
        assertThat(found.get().userId()).isEqualTo(userId);
        assertThat(found.get().email()).isEqualTo("alice@example.com");
    }

    @Test
    void getReturnsEmptyForAnUnknownToken() {
        assertThat(cache().get("never-cached")).isEmpty();
    }

    @Test
    void putAppliesTheConfiguredTtl() {
        cache().put("token-ttl", IntrospectionResult.active(UUID.randomUUID(), "bob@example.com"));

        Long remaining = template.getExpire(RedisIntrospectCache.key("token-ttl"), TimeUnit.SECONDS);

        assertThat(remaining).isNotNull();
        assertThat(remaining).isPositive().isLessThanOrEqualTo(TTL.toSeconds());
        assertThat(remaining).isGreaterThan(TTL.toSeconds() - 10);
    }

    @Test
    void aShorterTtlIsHonouredAndTheEntryExpires() throws InterruptedException {
        RedisIntrospectCache shortLived =
                new RedisIntrospectCache(template, new ObjectMapper(), Duration.ofSeconds(1));
        shortLived.put("token-expiring", IntrospectionResult.active(UUID.randomUUID(), "carol@example.com"));
        assertThat(shortLived.get("token-expiring")).isPresent();

        TimeUnit.MILLISECONDS.sleep(1500);

        assertThat(shortLived.get("token-expiring")).isEmpty();
    }

    @Test
    void evictRemovesTheEntry() {
        RedisIntrospectCache cache = cache();
        cache.put("token-evict", IntrospectionResult.active(UUID.randomUUID(), "dave@example.com"));
        assertThat(cache.get("token-evict")).isPresent();

        cache.evict("token-evict");

        assertThat(cache.get("token-evict")).isEmpty();
    }

    @Test
    void theKeyIsTheHashedTokenNeverTheRawToken() {
        String token = "super.secret.jwt";
        cache().put(token, IntrospectionResult.inactive());

        String key = RedisIntrospectCache.key(token);
        assertThat(key).startsWith("introspect:").doesNotContain(token);
        // SHA-256 hex is 64 chars
        assertThat(key).hasSize("introspect:".length() + 64);
        assertThat(template.keys("introspect:*")).containsExactly(key);
    }

    @Test
    void inactiveResultsRoundTripToo() {
        RedisIntrospectCache cache = cache();
        cache.put("token-inactive", IntrospectionResult.inactive());

        Optional<IntrospectionResult> found = cache.get("token-inactive");

        assertThat(found).isPresent();
        assertThat(found.get().active()).isFalse();
        assertThat(found.get().userId()).isNull();
    }

    @Test
    void blankTokensAreIgnored() {
        RedisIntrospectCache cache = cache();
        cache.put("", IntrospectionResult.inactive());
        cache.put(null, IntrospectionResult.inactive());

        assertThat(cache.get("")).isEmpty();
        assertThat(cache.get(null)).isEmpty();
        assertThat(template.keys("introspect:*")).isEmpty();
    }
}
