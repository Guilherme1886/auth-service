package com.example.authservice.application.usecase;

import com.example.authservice.domain.model.RefreshToken;
import com.example.authservice.domain.repository.RefreshTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class LogoutUseCase {

    private final RefreshTokenRepository refreshTokenRepository;

    public LogoutUseCase(RefreshTokenRepository refreshTokenRepository) {
        this.refreshTokenRepository = refreshTokenRepository;
    }

    /**
     * Revokes the refresh token of the current device. Idempotent: unknown or
     * already-revoked tokens are silently ignored so logout never leaks whether
     * a token existed.
     */
    @Transactional
    public void execute(String tokenValue) {
        refreshTokenRepository.findByToken(tokenValue).ifPresent(token -> {
            if (!token.isRevoked()) {
                refreshTokenRepository.save(token.revoke(Instant.now()));
            }
        });
    }
}
