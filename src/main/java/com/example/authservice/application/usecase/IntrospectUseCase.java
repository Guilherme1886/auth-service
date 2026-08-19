package com.example.authservice.application.usecase;

import com.example.authservice.application.port.IntrospectCache;
import com.example.authservice.application.port.TokenService;
import com.example.authservice.domain.model.User;
import com.example.authservice.domain.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class IntrospectUseCase {

    private final UserRepository userRepository;
    private final TokenService tokenService;
    private final IntrospectCache introspectCache;

    public IntrospectUseCase(UserRepository userRepository,
                             TokenService tokenService,
                             IntrospectCache introspectCache) {
        this.userRepository = userRepository;
        this.tokenService = tokenService;
        this.introspectCache = introspectCache;
    }

    /**
     * A token is {@code active} only when its signature and expiration are valid
     * AND the referenced user still exists and is ACTIVE.
     *
     * <p>Cache-aside: a hit is returned as-is; a miss validates the token and
     * caches the outcome for the configured TTL. Inactive results are cached too,
     * so a flood of bad tokens does not hammer the database.
     */
    @Transactional(readOnly = true)
    public IntrospectionResult execute(String accessToken) {
        Optional<IntrospectionResult> cached = introspectCache.get(accessToken);
        if (cached.isPresent()) {
            return cached.get();
        }

        IntrospectionResult result = validate(accessToken);
        introspectCache.put(accessToken, result);
        return result;
    }

    private IntrospectionResult validate(String accessToken) {
        return tokenService.validateAccessToken(accessToken)
                .flatMap(claims -> userRepository.findById(claims.userId()))
                .filter(User::isActive)
                .map(user -> IntrospectionResult.active(user.id(), user.email()))
                .orElseGet(IntrospectionResult::inactive);
    }
}
