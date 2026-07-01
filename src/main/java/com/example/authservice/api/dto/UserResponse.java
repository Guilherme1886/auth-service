package com.example.authservice.api.dto;

import com.example.authservice.domain.model.User;

import java.util.UUID;

public record UserResponse(
        UUID userId,
        String email,
        String status
) {
    public static UserResponse from(User user) {
        return new UserResponse(user.id(), user.email(), user.status().name());
    }
}
