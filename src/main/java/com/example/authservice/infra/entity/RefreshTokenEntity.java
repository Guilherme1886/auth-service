package com.example.authservice.infra.entity;

import com.example.authservice.domain.model.RefreshToken;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "refresh_tokens")
public class RefreshTokenEntity {

    @Id
    private UUID id;

    @Column(nullable = false, unique = true)
    private String token;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected RefreshTokenEntity() {
        // for JPA
    }

    public static RefreshTokenEntity fromDomain(RefreshToken token) {
        RefreshTokenEntity e = new RefreshTokenEntity();
        e.id = token.id();
        e.token = token.token();
        e.userId = token.userId();
        e.expiresAt = token.expiresAt();
        e.revokedAt = token.revokedAt();
        e.createdAt = token.createdAt();
        return e;
    }

    public RefreshToken toDomain() {
        return new RefreshToken(id, token, userId, expiresAt, revokedAt, createdAt);
    }
}
