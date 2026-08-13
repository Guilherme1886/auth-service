package com.example.authservice.infra.oauth;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * O GitHub omite o e-mail no {@code /user} quando o usuário o mantém privado. Nesse
 * caso é preciso consultar {@code /user/emails} e escolher o e-mail primário e
 * verificado. Esta seleção é isolada aqui para ser testável sem HTTP.
 */
final class GithubEmailResolver {

    private GithubEmailResolver() {
    }

    /**
     * Escolhe o melhor e-mail da lista do endpoint {@code /user/emails}:
     * preferência para primário + verificado; depois qualquer verificado;
     * por fim o primeiro disponível.
     */
    static Optional<String> pickBest(List<Map<String, Object>> emails) {
        if (emails == null || emails.isEmpty()) {
            return Optional.empty();
        }
        return emails.stream()
                .filter(e -> isTrue(e.get("primary")) && isTrue(e.get("verified")))
                .map(e -> asString(e.get("email")))
                .filter(s -> s != null && !s.isBlank())
                .findFirst()
                .or(() -> emails.stream()
                        .filter(e -> isTrue(e.get("verified")))
                        .map(e -> asString(e.get("email")))
                        .filter(s -> s != null && !s.isBlank())
                        .findFirst())
                .or(() -> emails.stream()
                        .map(e -> asString(e.get("email")))
                        .filter(s -> s != null && !s.isBlank())
                        .findFirst());
    }

    private static boolean isTrue(Object value) {
        return Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }
}
