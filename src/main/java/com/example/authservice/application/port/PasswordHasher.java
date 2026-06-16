package com.example.authservice.application.port;

/** Port for password hashing/verification (implemented with BCrypt in infra). */
public interface PasswordHasher {

    String hash(String rawPassword);

    boolean matches(String rawPassword, String hashedPassword);
}
