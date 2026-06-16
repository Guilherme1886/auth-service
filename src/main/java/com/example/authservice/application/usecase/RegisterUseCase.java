package com.example.authservice.application.usecase;

import com.example.authservice.application.port.PasswordHasher;
import com.example.authservice.application.port.TokenService;
import com.example.authservice.domain.exception.EmailAlreadyUsedException;
import com.example.authservice.domain.model.RefreshToken;
import com.example.authservice.domain.model.User;
import com.example.authservice.domain.repository.RefreshTokenRepository;
import com.example.authservice.domain.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class RegisterUseCase {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordHasher passwordHasher;
    private final TokenService tokenService;

    public RegisterUseCase(UserRepository userRepository,
                           RefreshTokenRepository refreshTokenRepository,
                           PasswordHasher passwordHasher,
                           TokenService tokenService) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordHasher = passwordHasher;
        this.tokenService = tokenService;
    }

    @Transactional
    public AuthTokens execute(String email, String rawPassword) {
        String normalizedEmail = email.trim().toLowerCase();
        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new EmailAlreadyUsedException(normalizedEmail);
        }

        Instant now = Instant.now();
        User user = userRepository.save(
                User.create(normalizedEmail, passwordHasher.hash(rawPassword), now));

        RefreshToken refreshToken = refreshTokenRepository.save(
                RefreshToken.issue(user.id(), now));

        String accessToken = tokenService.generateAccessToken(user);
        return new AuthTokens(accessToken, refreshToken.token());
    }
}
