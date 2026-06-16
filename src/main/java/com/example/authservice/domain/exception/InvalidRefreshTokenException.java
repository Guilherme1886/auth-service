package com.example.authservice.domain.exception;

public class InvalidRefreshTokenException extends AuthException {
    public InvalidRefreshTokenException() {
        super("Refresh token is invalid, revoked or expired");
    }
}
