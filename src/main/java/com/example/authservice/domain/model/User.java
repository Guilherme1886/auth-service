package com.example.authservice.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain model for an application user. Immutable record (Java 21);
 * state transitions produce a new instance via the {@code with*} helpers.
 */
public record User(
        UUID id,
        String email,
        String password,
        UserStatus status,
        Instant createdAt
) {

    /** Creates a brand-new ACTIVE user with the given BCrypt password hash. */
    public static User create(String email, String passwordHash, Instant now) {
        return new User(UUID.randomUUID(), email, passwordHash, UserStatus.ACTIVE, now);
    }

    public boolean isActive() {
        return status == UserStatus.ACTIVE;
    }

    public User withStatus(UserStatus newStatus) {
        return new User(id, email, password, newStatus, createdAt);
    }
}
