package com.example.authservice.application.usecase;

import com.example.authservice.application.port.TokenService;
import com.example.authservice.domain.exception.UserNotActiveException;
import com.example.authservice.domain.model.OAuthProvider;
import com.example.authservice.domain.model.RefreshToken;
import com.example.authservice.domain.model.User;
import com.example.authservice.domain.repository.RefreshTokenRepository;
import com.example.authservice.domain.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Login social. A partir do perfil do provedor (provider, providerId, email, name),
 * resolve a conta e emite tokens:
 *
 * <ul>
 *   <li>e-mail existe, sem esse provedor vinculado → <b>vincula</b> e autentica;</li>
 *   <li>e-mail existe, já vinculado ao provedor → <b>autentica</b>;</li>
 *   <li>e-mail não existe → <b>cria</b> conta nova sem senha e autentica.</li>
 * </ul>
 *
 * O e-mail é a chave de identidade entre provedores (um usuário pode ter Google e
 * GitHub vinculados à mesma conta).
 */
@Service
public class OAuthUseCase {

    private static final Logger log = LoggerFactory.getLogger(OAuthUseCase.class);

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final TokenService tokenService;

    public OAuthUseCase(UserRepository userRepository,
                        RefreshTokenRepository refreshTokenRepository,
                        TokenService tokenService) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.tokenService = tokenService;
    }

    @Transactional
    public AuthTokens execute(OAuthProvider provider, String providerId, String email, String name) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException(
                    "Provedor " + provider + " não forneceu e-mail; não é possível autenticar");
        }
        String normalizedEmail = email.trim().toLowerCase();
        Instant now = Instant.now();

        User user = userRepository.findByEmail(normalizedEmail)
                .map(existing -> reconcile(existing, provider, providerId, name))
                .orElseGet(() -> {
                    log.info("OAuth {}: criando conta nova para {}", provider, normalizedEmail);
                    return userRepository.save(
                            User.createOAuth(normalizedEmail, name, provider, providerId, now));
                });

        if (!user.isActive()) {
            throw new UserNotActiveException();
        }

        RefreshToken refreshToken = refreshTokenRepository.save(RefreshToken.issue(user.id(), now));
        String accessToken = tokenService.generateAccessToken(user);
        return new AuthTokens(accessToken, refreshToken.token());
    }

    /** Vincula o provedor à conta existente se ainda não estiver vinculado. */
    private User reconcile(User existing, OAuthProvider provider, String providerId, String name) {
        if (existing.providerId(provider) == null) {
            log.info("OAuth {}: vinculando à conta existente {}", provider, existing.email());
            return userRepository.save(existing.linkOAuth(provider, providerId, name));
        }
        log.info("OAuth {}: autenticando conta já vinculada {}", provider, existing.email());
        return existing;
    }
}
