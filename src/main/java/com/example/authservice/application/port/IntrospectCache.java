package com.example.authservice.application.port;

import com.example.authservice.application.usecase.IntrospectionResult;

import java.util.Optional;

/**
 * Cache port for token introspection (cache-aside). Implementations must be
 * fail-open: a cache outage degrades to a miss, never to a failed introspection.
 */
public interface IntrospectCache {

    /** Cached result for this token, or empty on a miss. */
    Optional<IntrospectionResult> get(String token);

    /** Stores the result under this token, honouring the configured TTL. */
    void put(String token, IntrospectionResult result);

    /** Drops the entry for this token (used on logout). */
    void evict(String token);
}
