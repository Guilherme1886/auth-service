package com.example.authservice.api.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * {@code accessToken} is optional: when present its cached introspection is
 * evicted on logout, so the next introspect re-validates the token.
 */
public record LogoutRequest(
        @NotBlank String refreshToken,
        String accessToken
) {
}
