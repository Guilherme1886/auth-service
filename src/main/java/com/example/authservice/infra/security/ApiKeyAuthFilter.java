package com.example.authservice.infra.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;

/**
 * Guards the internal {@code /users/**} endpoints with a shared secret passed in
 * the {@value #HEADER} header. These routes are meant for service-to-service
 * calls only; a missing or mismatched key is rejected with 401. The expected key
 * comes from {@code internal.api.key} (env {@code INTERNAL_API_KEY}).
 */
@Component
@Order(1)
public class ApiKeyAuthFilter extends OncePerRequestFilter {

    static final String HEADER = "X-Internal-Api-Key";
    private static final String PROTECTED_PATTERN = "/users/**";

    private final AntPathMatcher pathMatcher = new AntPathMatcher();
    private final ObjectMapper objectMapper;
    private final String expectedApiKey;

    public ApiKeyAuthFilter(ObjectMapper objectMapper,
                            @Value("${internal.api.key}") String expectedApiKey) {
        this.objectMapper = objectMapper;
        this.expectedApiKey = expectedApiKey;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !pathMatcher.match(PROTECTED_PATTERN, request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String provided = request.getHeader(HEADER);
        if (provided != null && provided.equals(expectedApiKey)) {
            filterChain.doFilter(request, response);
        } else {
            unauthorized(response);
        }
    }

    private void unauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Map.of(
                "error", "invalid_api_key",
                "message", "Missing or invalid internal API key"
        ));
    }
}
