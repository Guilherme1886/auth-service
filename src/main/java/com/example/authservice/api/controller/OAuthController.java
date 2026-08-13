package com.example.authservice.api.controller;

import com.example.authservice.api.dto.TokenResponse;
import com.example.authservice.application.port.OAuthUserInfoClient;
import com.example.authservice.application.port.OAuthUserInfoClient.OAuthUserInfo;
import com.example.authservice.application.usecase.AuthTokens;
import com.example.authservice.application.usecase.OAuthUseCase;
import com.example.authservice.domain.model.OAuthProvider;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

/**
 * Login social (OAuth2 authorization code flow) para Google e GitHub.
 *
 * <p>Fluxo: {@code GET /auth/{provider}} redireciona (302) o browser para a tela de
 * consentimento do provedor; o provedor chama de volta {@code GET /auth/{provider}/callback?code=...},
 * que troca o code pelo perfil do usuário e devolve os tokens (JWT + refresh).
 *
 * <p>Em produção o callback normalmente redirecionaria para o SPA carregando o token;
 * aqui devolvemos o {@link TokenResponse} em JSON para manter o contrato consistente
 * com {@code /auth/login} e {@code /auth/register}.
 */
@RestController
@RequestMapping("/auth")
public class OAuthController {

    private final ClientRegistrationRepository registrations;
    private final OAuthUserInfoClient userInfoClient;
    private final OAuthUseCase oauthUseCase;

    public OAuthController(ClientRegistrationRepository registrations,
                           OAuthUserInfoClient userInfoClient,
                           OAuthUseCase oauthUseCase) {
        this.registrations = registrations;
        this.userInfoClient = userInfoClient;
        this.oauthUseCase = oauthUseCase;
    }

    @GetMapping("/google")
    public ResponseEntity<Void> google(HttpServletRequest request) {
        return authorizeRedirect(OAuthProvider.GOOGLE, request);
    }

    @GetMapping("/google/callback")
    public ResponseEntity<TokenResponse> googleCallback(@RequestParam("code") String code,
                                                        HttpServletRequest request) {
        return handleCallback(OAuthProvider.GOOGLE, code, request);
    }

    @GetMapping("/github")
    public ResponseEntity<Void> github(HttpServletRequest request) {
        return authorizeRedirect(OAuthProvider.GITHUB, request);
    }

    @GetMapping("/github/callback")
    public ResponseEntity<TokenResponse> githubCallback(@RequestParam("code") String code,
                                                        HttpServletRequest request) {
        return handleCallback(OAuthProvider.GITHUB, code, request);
    }

    private ResponseEntity<Void> authorizeRedirect(OAuthProvider provider, HttpServletRequest request) {
        ClientRegistration reg = registrations.findByRegistrationId(provider.registrationId());
        String url = UriComponentsBuilder
                .fromUriString(reg.getProviderDetails().getAuthorizationUri())
                .queryParam("response_type", "code")
                .queryParam("client_id", reg.getClientId())
                .queryParam("scope", String.join(" ", reg.getScopes()))
                .queryParam("redirect_uri", callbackUri(provider, request))
                .queryParam("state", UUID.randomUUID().toString())
                .encode()
                .build()
                .toUriString();
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url)).build();
    }

    private ResponseEntity<TokenResponse> handleCallback(OAuthProvider provider, String code,
                                                         HttpServletRequest request) {
        OAuthUserInfo info = userInfoClient.fetch(provider, code, callbackUri(provider, request));
        AuthTokens tokens = oauthUseCase.execute(provider, info.providerId(), info.email(), info.name());
        return ResponseEntity.ok(TokenResponse.bearer(tokens.accessToken(), tokens.refreshToken()));
    }

    /** URL absoluta deste serviço para o callback do provedor (mesma nos dois passos do flow). */
    private String callbackUri(OAuthProvider provider, HttpServletRequest request) {
        String base = ServletUriComponentsBuilder.fromRequestUri(request)
                .replacePath(null)
                .replaceQuery(null)
                .build()
                .toUriString();
        return base + "/auth/" + provider.registrationId() + "/callback";
    }
}
