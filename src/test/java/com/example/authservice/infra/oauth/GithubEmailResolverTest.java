package com.example.authservice.infra.oauth;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GithubEmailResolverTest {

    @Test
    void picksPrimaryVerifiedEmail() {
        List<Map<String, Object>> emails = List.of(
                Map.of("email", "secondary@example.com", "primary", false, "verified", true),
                Map.of("email", "primary@example.com", "primary", true, "verified", true),
                Map.of("email", "unverified@example.com", "primary", false, "verified", false)
        );
        assertThat(GithubEmailResolver.pickBest(emails)).contains("primary@example.com");
    }

    @Test
    void fallsBackToAnyVerifiedWhenNoPrimary() {
        List<Map<String, Object>> emails = List.of(
                Map.of("email", "unverified@example.com", "primary", true, "verified", false),
                Map.of("email", "verified@example.com", "primary", false, "verified", true)
        );
        assertThat(GithubEmailResolver.pickBest(emails)).contains("verified@example.com");
    }

    @Test
    void emptyWhenNoEmails() {
        assertThat(GithubEmailResolver.pickBest(List.of())).isEmpty();
        assertThat(GithubEmailResolver.pickBest(null)).isEmpty();
    }
}
