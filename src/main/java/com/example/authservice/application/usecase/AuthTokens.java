package com.example.authservice.application.usecase;

/** Pair of tokens returned by register/login/refresh use cases. */
public record AuthTokens(String accessToken, String refreshToken) {
}
