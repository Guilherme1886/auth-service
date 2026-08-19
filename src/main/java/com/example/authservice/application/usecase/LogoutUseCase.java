package com.example.authservice.application.usecase;

import com.example.authservice.application.port.IntrospectCache;
import com.example.authservice.domain.repository.RefreshTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class LogoutUseCase {

    private final RefreshTokenRepository refreshTokenRepository;
    private final IntrospectCache introspectCache;

    public LogoutUseCase(RefreshTokenRepository refreshTokenRepository, IntrospectCache introspectCache) {
        this.refreshTokenRepository = refreshTokenRepository;
        this.introspectCache = introspectCache;
    }

    /**
     * Revokes the refresh token of the current device. Idempotent: unknown or
     * already-revoked tokens are silently ignored so logout never leaks whether
     * a token existed.
     *
     * <p>The access token, when supplied, is evicted from the introspection cache
     * so the next introspect re-validates instead of replaying a cached "active".
     * The JWT itself stays valid until it expires — eviction removes the cache
     * entry, not the token.
     */
    @Transactional
    public void execute(String tokenValue, String accessToken) {
        refreshTokenRepository.findByToken(tokenValue).ifPresent(token -> {
            if (!token.isRevoked()) {
                refreshTokenRepository.save(token.revoke(Instant.now()));
            }
        });
        introspectCache.evict(accessToken);
    }

    /** Logout without an access token to invalidate. */
    @Transactional
    public void execute(String tokenValue) {
        execute(tokenValue, null);
    }
}
