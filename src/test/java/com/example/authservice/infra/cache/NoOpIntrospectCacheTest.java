package com.example.authservice.infra.cache;

import com.example.authservice.application.port.IntrospectCache;
import com.example.authservice.application.usecase.IntrospectionResult;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class NoOpIntrospectCacheTest {

    private final IntrospectCache cache = new NoOpIntrospectCache();

    @Test
    void getAlwaysMisses() {
        cache.put("token", IntrospectionResult.active(UUID.randomUUID(), "alice@example.com"));

        assertThat(cache.get("token")).isEmpty();
    }

    @Test
    void putAndEvictAreSilentNoOps() {
        assertThatCode(() -> {
            cache.put(null, null);
            cache.evict(null);
            cache.evict("token");
        }).doesNotThrowAnyException();
    }
}
