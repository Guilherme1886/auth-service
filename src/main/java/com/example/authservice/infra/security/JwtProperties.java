package com.example.authservice.infra.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * JWT settings. {@code accessTtlMinutes} defaults to 15 minutes per the spec.
 * {@code secret} must be a Base64-encoded key of at least 256 bits for HS256.
 */
@ConfigurationProperties(prefix = "auth.jwt")
public record JwtProperties(
        String secret,
        long accessTtlMinutes,
        String issuer
) {
    public JwtProperties {
        if (accessTtlMinutes <= 0) {
            accessTtlMinutes = 15;
        }
        if (issuer == null || issuer.isBlank()) {
            issuer = "auth-service";
        }
    }
}
