package com.example.authservice.infra.oauth;

import com.example.authservice.application.port.OAuthUserInfoClient;
import com.example.authservice.domain.model.OAuthProvider;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * Implementação real do {@link OAuthUserInfoClient} usando as {@link ClientRegistration}
 * configuradas em {@code spring.security.oauth2.client.registration.*}:
 * troca o authorization code por um access token e chama o userinfo do provedor.
 *
 * <p>GitHub: quando o e-mail é privado, o {@code /user} não o retorna; então consultamos
 * {@code /user/emails} e escolhemos o primário verificado ({@link GithubEmailResolver}).
 */
@Component
public class SpringOAuthUserInfoClient implements OAuthUserInfoClient {

    private static final String GITHUB_EMAILS_URI = "https://api.github.com/user/emails";

    private final ClientRegistrationRepository registrations;
    private final RestClient restClient;

    public SpringOAuthUserInfoClient(ClientRegistrationRepository registrations,
                                     RestClient.Builder restClientBuilder) {
        this.registrations = registrations;
        this.restClient = restClientBuilder.build();
    }

    @Override
    public OAuthUserInfo fetch(OAuthProvider provider, String code, String redirectUri) {
        ClientRegistration reg = registrations.findByRegistrationId(provider.registrationId());
        if (reg == null) {
            throw new IllegalStateException("Registration não configurada: " + provider.registrationId());
        }
        String accessToken = exchangeCodeForToken(reg, code, redirectUri);
        Map<String, Object> userInfo = getUserInfo(reg, accessToken);
        return switch (provider) {
            case GOOGLE -> fromGoogle(userInfo);
            case GITHUB -> fromGithub(userInfo, accessToken);
        };
    }

    private String exchangeCodeForToken(ClientRegistration reg, String code, String redirectUri) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", redirectUri);
        form.add("client_id", reg.getClientId());
        form.add("client_secret", reg.getClientSecret());

        Map<String, Object> response = restClient.post()
                .uri(reg.getProviderDetails().getTokenUri())
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON)
                .body(form)
                .retrieve()
                .body(MAP_TYPE);
        if (response == null || response.get("access_token") == null) {
            throw new IllegalStateException("Provedor não retornou access_token na troca do code");
        }
        return response.get("access_token").toString();
    }

    private Map<String, Object> getUserInfo(ClientRegistration reg, String accessToken) {
        Map<String, Object> userInfo = restClient.get()
                .uri(reg.getProviderDetails().getUserInfoEndpoint().getUri())
                .header("Authorization", "Bearer " + accessToken)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(MAP_TYPE);
        if (userInfo == null) {
            throw new IllegalStateException("Provedor não retornou userinfo");
        }
        return userInfo;
    }

    private OAuthUserInfo fromGoogle(Map<String, Object> userInfo) {
        String providerId = asString(userInfo.get("sub"));
        String email = asString(userInfo.get("email"));
        String name = asString(userInfo.get("name"));
        return new OAuthUserInfo(providerId, email, name);
    }

    @SuppressWarnings("unchecked")
    private OAuthUserInfo fromGithub(Map<String, Object> userInfo, String accessToken) {
        String providerId = asString(userInfo.get("id"));
        String name = asString(userInfo.get("name"));
        String email = asString(userInfo.get("email"));

        // E-mail privado: buscar em /user/emails e escolher o primário verificado.
        if (email == null || email.isBlank()) {
            List<Map<String, Object>> emails = restClient.get()
                    .uri(GITHUB_EMAILS_URI)
                    .header("Authorization", "Bearer " + accessToken)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(List.class);
            email = GithubEmailResolver.pickBest(emails).orElse(null);
        }
        return new OAuthUserInfo(providerId, email, name);
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }

    @SuppressWarnings("unchecked")
    private static final Class<Map<String, Object>> MAP_TYPE = (Class<Map<String, Object>>) (Class<?>) Map.class;
}
