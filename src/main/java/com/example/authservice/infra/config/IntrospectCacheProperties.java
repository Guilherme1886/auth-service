package com.example.authservice.infra.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Introspection cache settings. {@code ttlSeconds} defaults to 5 minutes and
 * must stay below the access-token TTL so a cached entry never outlives the
 * token it describes.
 */
@ConfigurationProperties(prefix = "cache.introspect")
public record IntrospectCacheProperties(long ttlSeconds) {

    public IntrospectCacheProperties {
        if (ttlSeconds <= 0) {
            ttlSeconds = 300;
        }
    }
}
