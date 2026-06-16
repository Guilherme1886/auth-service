package com.example.authservice.api.dto;

import java.util.UUID;

public record IntrospectResponse(
        boolean active,
        UUID userId,
        String email
) {
    public static IntrospectResponse inactive() {
        return new IntrospectResponse(false, null, null);
    }

    public static IntrospectResponse active(UUID userId, String email) {
        return new IntrospectResponse(true, userId, email);
    }
}
