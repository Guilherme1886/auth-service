package com.example.authservice.application.port;

import com.example.authservice.domain.model.OAuthProvider;

/**
 * Porta para obter o perfil do usuário no provedor OAuth a partir do
 * {@code code} do authorization code flow. A implementação (infra) troca o code
 * por um access token e chama o endpoint de userinfo do provedor.
 */
public interface OAuthUserInfoClient {

    OAuthUserInfo fetch(OAuthProvider provider, String code, String redirectUri);

    /** Perfil normalizado retornado pelo provedor. {@code name} pode ser nulo. */
    record OAuthUserInfo(String providerId, String email, String name) {
    }
}
