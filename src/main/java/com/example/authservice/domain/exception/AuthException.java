package com.example.authservice.domain.exception;

/** Base type for domain-level authentication errors. */
public abstract class AuthException extends RuntimeException {
    protected AuthException(String message) {
        super(message);
    }
}
