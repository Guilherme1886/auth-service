package com.example.authservice.application.usecase;

import com.example.authservice.application.port.TokenService;
import com.example.authservice.domain.model.User;
import com.example.authservice.domain.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IntrospectUseCase {

    private final UserRepository userRepository;
    private final TokenService tokenService;

    public IntrospectUseCase(UserRepository userRepository, TokenService tokenService) {
        this.userRepository = userRepository;
        this.tokenService = tokenService;
    }

    /**
     * A token is {@code active} only when its signature and expiration are valid
     * AND the referenced user still exists and is ACTIVE.
     */
    @Transactional(readOnly = true)
    public IntrospectionResult execute(String accessToken) {
        return tokenService.validateAccessToken(accessToken)
                .flatMap(claims -> userRepository.findById(claims.userId()))
                .filter(User::isActive)
                .map(user -> IntrospectionResult.active(user.id(), user.email()))
                .orElseGet(IntrospectionResult::inactive);
    }
}
