package com.example.authservice.application.usecase;

import com.example.authservice.application.port.TokenService;
import com.example.authservice.domain.exception.InvalidRefreshTokenException;
import com.example.authservice.domain.exception.UserNotActiveException;
import com.example.authservice.domain.model.RefreshToken;
import com.example.authservice.domain.model.User;
import com.example.authservice.domain.repository.RefreshTokenRepository;
import com.example.authservice.domain.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
public class RefreshUseCase {

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final TokenService tokenService;

    public RefreshUseCase(UserRepository userRepository,
                          RefreshTokenRepository refreshTokenRepository,
                          TokenService tokenService) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.tokenService = tokenService;
    }

    /**
     * Validates a stored refresh token and issues a fresh access token.
     * The refresh token itself is kept (no rotation), so the same value is
     * returned to the caller.
     */
    @Transactional
    public AuthTokens execute(String tokenValue) {
        Instant now = Instant.now();
        RefreshToken refreshToken = refreshTokenRepository.findByToken(tokenValue)
                .orElseThrow(InvalidRefreshTokenException::new);

        if (!refreshToken.isValid(now)) {
            throw new InvalidRefreshTokenException();
        }

        User user = userRepository.findById(refreshToken.userId())
                .orElseThrow(InvalidRefreshTokenException::new);
        if (!user.isActive()) {
            throw new UserNotActiveException();
        }

        String accessToken = tokenService.generateAccessToken(user);
        return new AuthTokens(accessToken, refreshToken.token());
    }
}
