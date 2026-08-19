package com.example.authservice.infra.config;

import com.example.authservice.application.port.IntrospectCache;
import com.example.authservice.infra.cache.NoOpIntrospectCache;
import com.example.authservice.infra.cache.RedisIntrospectCache;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

/**
 * Wires the introspection cache. {@code redis.enabled=true} (the default) backs
 * it with Redis; {@code false} swaps in the no-op cache so the service boots and
 * serves traffic without a Redis instance.
 */
@Configuration
public class CacheConfig {

    @Bean
    @ConditionalOnProperty(name = "redis.enabled", havingValue = "true", matchIfMissing = true)
    public IntrospectCache redisIntrospectCache(StringRedisTemplate redisTemplate,
                                                ObjectMapper objectMapper,
                                                IntrospectCacheProperties properties) {
        return new RedisIntrospectCache(redisTemplate, objectMapper, Duration.ofSeconds(properties.ttlSeconds()));
    }

    @Bean
    @ConditionalOnProperty(name = "redis.enabled", havingValue = "false")
    public IntrospectCache noOpIntrospectCache() {
        return new NoOpIntrospectCache();
    }
}
