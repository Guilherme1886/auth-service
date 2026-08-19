package com.example.authservice.infra.cache;

import com.example.authservice.application.port.IntrospectCache;
import com.example.authservice.application.usecase.IntrospectionResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Redis-backed introspection cache.
 *
 * <p>The key is {@code introspect:<sha256(token)>} — never the raw JWT, so a dump
 * of the keyspace cannot be replayed as a bearer token. The value is the
 * {@link IntrospectionResult} as JSON, expiring after the configured TTL.
 *
 * <p>Redis failures are swallowed: the cache is an optimisation, and an
 * unreachable Redis must not take authentication down with it.
 */
public class RedisIntrospectCache implements IntrospectCache {

    private static final Logger log = LoggerFactory.getLogger(RedisIntrospectCache.class);
    private static final String KEY_PREFIX = "introspect:";

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Duration ttl;

    public RedisIntrospectCache(StringRedisTemplate redis, ObjectMapper objectMapper, Duration ttl) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.ttl = ttl;
    }

    @Override
    public Optional<IntrospectionResult> get(String token) {
        if (isBlank(token)) {
            return Optional.empty();
        }
        try {
            String json = redis.opsForValue().get(key(token));
            if (json == null) {
                return Optional.empty();
            }
            return Optional.of(objectMapper.readValue(json, IntrospectionResult.class));
        } catch (Exception e) {
            log.warn("Introspect cache read failed, falling back to token validation: {}", e.toString());
            return Optional.empty();
        }
    }

    @Override
    public void put(String token, IntrospectionResult result) {
        if (isBlank(token) || result == null) {
            return;
        }
        try {
            redis.opsForValue().set(key(token), objectMapper.writeValueAsString(result), ttl);
        } catch (Exception e) {
            log.warn("Introspect cache write failed: {}", e.toString());
        }
    }

    @Override
    public void evict(String token) {
        if (isBlank(token)) {
            return;
        }
        try {
            redis.delete(key(token));
        } catch (Exception e) {
            log.warn("Introspect cache evict failed: {}", e.toString());
        }
    }

    /** The Redis key for a token: prefix + SHA-256 hex, never the token itself. */
    public static String key(String token) {
        return KEY_PREFIX + sha256(token);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required by the JVM spec", e);
        }
    }
}
