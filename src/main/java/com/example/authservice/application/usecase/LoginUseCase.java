package com.example.authservice.application.usecase;

import com.example.authservice.application.port.PasswordHasher;
import com.example.authservice.application.port.TokenService;
import com.example.authservice.domain.exception.InvalidCredentialsException;
import com.example.authservice.domain.exception.UserNotActiveException;
import com.example.authservice.domain.model.RefreshToken;
import com.example.authservice.domain.model.User;
import com.example.authservice.domain.repository.RefreshTokenRepository;
import com.example.authservice.domain.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class LoginUseCase {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordHasher passwordHasher;
    private final TokenService tokenService;

    public LoginUseCase(UserRepository userRepository,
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
        User user = userRepository.findByEmail(normalizedEmail)
                .orElseThrow(InvalidCredentialsException::new);

        // Conta apenas-OAuth (sem senha local): não pode logar por senha.
        if (user.password() == null || !passwordHasher.matches(rawPassword, user.password())) {
            throw new InvalidCredentialsException();
        }
        if (!user.isActive()) {
            throw new UserNotActiveException();
        }

        Instant now = Instant.now();
        RefreshToken refreshToken = refreshTokenRepository.save(
                RefreshToken.issue(user.id(), now));

        String accessToken = tokenService.generateAccessToken(user);
        return new AuthTokens(accessToken, refreshToken.token());
    }
}
