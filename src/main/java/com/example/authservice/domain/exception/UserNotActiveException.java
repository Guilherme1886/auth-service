package com.example.authservice.domain.exception;

public class UserNotActiveException extends AuthException {
    public UserNotActiveException() {
        super("User is not ACTIVE");
    }
}
