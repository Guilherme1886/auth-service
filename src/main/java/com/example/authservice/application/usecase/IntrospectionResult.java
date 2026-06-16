package com.example.authservice.application.usecase;

import java.util.UUID;

/** Outcome of an access-token introspection. */
public record IntrospectionResult(boolean active, UUID userId, String email) {

    public static IntrospectionResult inactive() {
        return new IntrospectionResult(false, null, null);
    }

    public static IntrospectionResult active(UUID userId, String email) {
        return new IntrospectionResult(true, userId, email);
    }
}
