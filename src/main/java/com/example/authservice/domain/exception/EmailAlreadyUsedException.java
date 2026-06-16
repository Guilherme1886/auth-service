package com.example.authservice.domain.exception;

public class EmailAlreadyUsedException extends AuthException {
    public EmailAlreadyUsedException(String email) {
        super("Email already in use: " + email);
    }
}
