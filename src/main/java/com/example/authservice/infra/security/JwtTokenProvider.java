package com.example.authservice.infra.security;

import com.example.authservice.application.port.TokenService;
import com.example.authservice.domain.model.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/**
 * Issues and validates stateless access tokens (HS256 JWT).
 * The token subject carries the user id; the email is an extra claim.
 */
@Component
public class JwtTokenProvider implements TokenService {

    private final SecretKey key;
    private final long accessTtlMinutes;
    private final String issuer;

    public JwtTokenProvider(JwtProperties properties) {
        this.key = Keys.hmacShaKeyFor(Decoders.BASE64.decode(properties.secret()));
        this.accessTtlMinutes = properties.accessTtlMinutes();
        this.issuer = properties.issuer();
    }

    /** Generates a 15-minute (default) access token for the given user. */
    @Override
    public String generateAccessToken(User user) {
        Instant now = Instant.now();
        Instant expiry = now.plusSeconds(accessTtlMinutes * 60);
        return Jwts.builder()
                .issuer(issuer)
                .subject(user.id().toString())
                .claim("email", user.email())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(key)
                .compact();
    }

    /**
     * Validates the signature and expiration of the token.
     *
     * @return the decoded claims, or empty if the token is malformed,
     *         tampered with or expired.
     */
    @Override
    public Optional<TokenClaims> validateAccessToken(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .requireIssuer(issuer)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            UUID userId = UUID.fromString(claims.getSubject());
            String email = claims.get("email", String.class);
            return Optional.of(new TokenClaims(userId, email));
        } catch (JwtException | IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
