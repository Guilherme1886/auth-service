package com.example.authservice.application.port;

import com.example.authservice.domain.model.User;

import java.util.Optional;
import java.util.UUID;

/** Port for issuing and validating stateless access tokens (JWT in infra). */
public interface TokenService {

    String generateAccessToken(User user);

    /** Validates signature + expiration; empty if invalid. */
    Optional<TokenClaims> validateAccessToken(String token);

    record TokenClaims(UUID userId, String email) {
    }
}
