package com.example.authservice.infra.cache;

import com.example.authservice.application.port.IntrospectCache;
import com.example.authservice.application.usecase.IntrospectionResult;

import java.util.Optional;

/**
 * Cache used when {@code redis.enabled=false}: every lookup misses, so the
 * service runs with no Redis at all and introspection always hits the token
 * validation path.
 */
public class NoOpIntrospectCache implements IntrospectCache {

    @Override
    public Optional<IntrospectionResult> get(String token) {
        return Optional.empty();
    }

    @Override
    public void put(String token, IntrospectionResult result) {
        // no-op
    }

    @Override
    public void evict(String token) {
        // no-op
    }
}
