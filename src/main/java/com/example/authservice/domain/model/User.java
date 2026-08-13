package com.example.authservice.domain.model;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain model for an application user. Immutable record (Java 21);
 * state transitions produce a new instance via the {@code with*}/{@code link*} helpers.
 *
 * <p>{@code password} is optional: users created via login social (OAuth) não têm
 * senha local ({@code password == null}). {@code googleId}/{@code githubId} guardam
 * a identidade externa quando a conta está vinculada a um provedor.
 */
public record User(
        UUID id,
        String email,
        String password,
        String name,
        String googleId,
        String githubId,
        UserStatus status,
        Instant createdAt
) {

    /** Creates a brand-new ACTIVE user with the given BCrypt password hash. */
    public static User create(String email, String passwordHash, Instant now) {
        return new User(UUID.randomUUID(), email, passwordHash, null, null, null,
                UserStatus.ACTIVE, now);
    }

    /** Creates a brand-new ACTIVE user autenticado por um provedor OAuth (sem senha). */
    public static User createOAuth(String email, String name,
                                   OAuthProvider provider, String providerId, Instant now) {
        String google = provider == OAuthProvider.GOOGLE ? providerId : null;
        String github = provider == OAuthProvider.GITHUB ? providerId : null;
        return new User(UUID.randomUUID(), email, null, name, google, github,
                UserStatus.ACTIVE, now);
    }

    public boolean isActive() {
        return status == UserStatus.ACTIVE;
    }

    /** Id externo já vinculado para o provedor (null se ainda não vinculado). */
    public String providerId(OAuthProvider provider) {
        return provider == OAuthProvider.GOOGLE ? googleId : githubId;
    }

    /**
     * Vincula esta conta a um provedor OAuth, preenchendo o id externo e — se ainda
     * não houver — o nome de exibição. Não sobrescreve um id já existente do provedor.
     */
    public User linkOAuth(OAuthProvider provider, String providerId, String maybeName) {
        String newName = (name == null || name.isBlank()) ? maybeName : name;
        String google = provider == OAuthProvider.GOOGLE ? providerId : googleId;
        String github = provider == OAuthProvider.GITHUB ? providerId : githubId;
        return new User(id, email, password, newName, google, github, status, createdAt);
    }

    public User withStatus(UserStatus newStatus) {
        return new User(id, email, password, name, googleId, githubId, newStatus, createdAt);
    }
}
