package com.example.authservice.infra.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * The auth endpoints are public (they bootstrap authentication themselves), so
 * the chain is stateless and permits {@code /auth/**}. Everything else requires
 * authentication should this service grow protected resources.
 */
@Configuration
public class SecurityConfig {

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // /users/** is guarded by ApiKeyAuthFilter, not by Spring Security auth.
                        .requestMatchers("/auth/**", "/users/**", "/actuator/health").permitAll()
                        .anyRequest().authenticated());
        return http.build();
    }
}
