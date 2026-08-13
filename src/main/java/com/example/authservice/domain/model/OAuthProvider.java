package com.example.authservice.domain.model;

/**
 * Provedores de login social suportados. O {@code registrationId} casa com a
 * chave em {@code spring.security.oauth2.client.registration.*}.
 */
public enum OAuthProvider {
    GOOGLE("google"),
    GITHUB("github");

    private final String registrationId;

    OAuthProvider(String registrationId) {
        this.registrationId = registrationId;
    }

    public String registrationId() {
        return registrationId;
    }

    public static OAuthProvider fromRegistrationId(String id) {
        for (OAuthProvider p : values()) {
            if (p.registrationId.equalsIgnoreCase(id)) {
                return p;
            }
        }
        throw new IllegalArgumentException("Provedor OAuth desconhecido: " + id);
    }
}
