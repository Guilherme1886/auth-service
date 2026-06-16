package com.example.authservice.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Persistent refresh token. The {@code token} value is a freshly generated UUID
 * string handed to the client; {@code revokedAt == null} means the token is still
 * valid (until {@code expiresAt}).
 */
public record RefreshToken(
        UUID id,
        String token,
        UUID userId,
        Instant expiresAt,
        Instant revokedAt,
        Instant createdAt
) {

    public static final long TTL_DAYS = 30;

    public static RefreshToken issue(UUID userId, Instant now) {
        return new RefreshToken(
                UUID.randomUUID(),
                UUID.randomUUID().toString(),
                userId,
                now.plusSeconds(TTL_DAYS * 24 * 60 * 60),
                null,
                now
        );
    }

    public boolean isRevoked() {
        return revokedAt != null;
    }

    public boolean isExpired(Instant now) {
        return now.isAfter(expiresAt);
    }

    public boolean isValid(Instant now) {
        return !isRevoked() && !isExpired(now);
    }

    public RefreshToken revoke(Instant now) {
        return new RefreshToken(id, token, userId, expiresAt, now, createdAt);
    }
}
